package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.SimpleContainer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.*;

/** Twelve persistent owner slots, shared by every bag; stacks never carry contents. */
public final class ArtifactBags {
    public static final int SIZE=12;
    private static final Map<MinecraftServer,Map<UUID,Session>> SESSIONS=new IdentityHashMap<>();
    private static final java.util.concurrent.ConcurrentMap<UUID,BundleContents> VIEWS=new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<ServerPlayer,Float> LOADED_HEALTH=new IdentityHashMap<>();
    private ArtifactBags() {}
    static final class Storage extends SavedData {
        static final Codec<Storage> CODEC=ItemStack.OPTIONAL_CODEC.listOf(0,SIZE).fieldOf("items")
                .xmap(Storage::new,Storage::items).codec();
        long revision;
        int selected=-1;
        BundleContents projection;
        long projectionRevision=Long.MIN_VALUE;
        final SimpleContainer inventory=new SimpleContainer(SIZE) {
            @Override public void setChanged(){super.setChanged();revision++;Storage.this.setDirty();}
            @Override public boolean canPlaceItem(int slot,ItemStack stack){return ArtifactItems.isArtifact(stack)&&stack.getCount()==1;}
        };
        Storage(List<ItemStack> saved){for(int i=0;i<saved.size();i++)inventory.setItem(i,saved.get(i));}
        List<ItemStack> items(){var result=new ArrayList<ItemStack>(SIZE);for(int i=0;i<SIZE;i++)result.add(inventory.getItem(i));return result;}
        /** Main-thread migration before snapshots/passive reads; dirty only actual component changes. */
        boolean refreshArtifacts(){
            boolean changed=false;
            for(int i=0;i<SIZE;i++){
                var item=inventory.getItem(i);if(item.isEmpty())continue;
                var before=item.copy();ArtifactItems.refresh(item);
                changed|=!ItemStack.isSameItemSameComponents(before,item);
            }
            if(changed)inventory.setChanged();
            return changed;
        }
    }
    private static final class Session {
        final Storage storage;ServerPlayer player;long revision=Long.MIN_VALUE;
        Session(Storage storage){this.storage=storage;}
    }
    static Storage storage(ServerPlayer player){
        var type=new SavedDataType<>(Govnoshevanie2.id("artifact_bags/"+player.getUUID()),
                ()->new Storage(List.of()),Storage.CODEC,DataFixTypes.LEVEL);
        return player.level().getServer().overworld().getDataStorage().computeIfAbsent(type);
    }
    public static boolean carriesBag(ServerPlayer player){
        if(!player.isAlive()||player.isSpectator())return false;
        var inventory=player.getInventory();
        for(int i=0;i<inventory.getContainerSize();i++)if(inventory.getItem(i).is(Content.ARTIFACT_BAG))return true;
        return false;
    }
    /** Native player loading clamps Health before the inventory's bag passives are available. */
    public static void loadedHealth(ServerPlayer player,float savedHealth){
        LOADED_HEALTH.remove(player);
        float missing=savedHealth-player.getHealth();
        if(Float.isFinite(missing)&&missing>0&&player.isAlive())LOADED_HEALTH.put(player,missing);
    }
    /** Restore only HP lost to loading, retaining any subsequent damage or healing. */
    private static void restoreLoadedHealth(ServerPlayer player,boolean finalPass){
        Float missing=LOADED_HEALTH.remove(player);
        if(missing==null||!player.isAlive())return;
        float before=player.getHealth();
        float restored=Math.min(before+missing,player.getMaxHealth());
        if(restored>before)player.setHealth(restored);
        float remaining=missing-Math.max(0,restored-before);
        if(!finalPass&&remaining>0)LOADED_HEALTH.put(player,remaining);
    }
    private static void joined(ServerPlayer player){
        publish(player);
        if(carriesBag(player))ArtifactPassives.refresh(player,storage(player).items(),true);
        restoreLoadedHealth(player,false);
    }
    public static BundleContents contents(ServerPlayer player){
        var storage=storage(player);
        if(storage.projection!=null&&storage.projectionRevision==storage.revision)return storage.projection;
        storage.refreshArtifacts();
        var rows=new ArrayList<ItemStackTemplate>();
        for(var item:storage.items())if(!item.isEmpty()){
            rows.add(ItemStackTemplate.fromStack(item));
        }
        var editor=new BundleContents(rows).asMutable();
        if(storage.selected>=0&&storage.selected<rows.size())editor.toggleSelectedItem(storage.selected);
        storage.projection=editor.toImmutable();storage.projectionRevision=storage.revision;
        storage.selected=storage.projection.getSelectedItemIndex();
        return storage.projection;
    }
    /** Packet encoders may run off-thread; these snapshots never expose mutable storage. */
    public static BundleContents view(UUID owner){return VIEWS.getOrDefault(owner,BundleContents.EMPTY);}
    private static void publish(ServerPlayer player){VIEWS.put(player.getUUID(),contents(player));}
    /** Hydrate only for the synchronous vanilla operation, then strip before inventory saves. */
    public static <T> T interact(ServerPlayer player,ItemStack bag,java.util.function.Supplier<T> action){
        var storage=storage(player);
        var before=contents(player);
        bag.set(DataComponents.BUNDLE_CONTENTS,before);
        try{return action.get();}
        finally{
            var after=bag.getOrDefault(DataComponents.BUNDLE_CONTENTS,BundleContents.EMPTY);
            bag.set(DataComponents.BUNDLE_CONTENTS,BundleContents.EMPTY);
            // Vanilla equality deliberately ignores the transient scroll selection.
            boolean changed=!before.equals(after);
            if(changed||before.getSelectedItemIndex()!=after.getSelectedItemIndex()){
                if(changed){
                    var rows=after.itemCopies().toList();
                    int count=rows.stream().mapToInt(ItemStack::getCount).sum();
                    if(count>SIZE||rows.stream().anyMatch(row->!ArtifactItems.isArtifact(row)))throw new IllegalStateException("Invalid artifact bundle transaction");
                    storage.inventory.clearContent();int slot=0;
                    for(var row:rows)for(int n=0;n<row.getCount();n++)storage.inventory.setItem(slot++,row.copyWithCount(1));
                }
                // Insertion can migrate a legacy artifact too; discard its stale pre-migration snapshot.
                boolean refreshed=changed&&storage.refreshArtifacts();
                storage.selected=after.getSelectedItemIndex();
                storage.projection=refreshed?null:after;storage.projectionRevision=storage.revision;
                publish(player);
                // Native BundleContents.STREAM_CODEC omits selectedItem entirely.
                // A selection-only full-state echo therefore replaces the client's
                // locally selected bundle with index -1 after every wheel step.
                // Keep selection in this owner's immutable snapshot; only item
                // changes need inventory reconciliation or passive recalculation.
                if(changed)player.containerMenu.broadcastFullState();
            }
        }
    }
    public static void select(ServerPlayer player,int slot,int selected){
        var menu=player.containerMenu;
        if(slot<0||slot>=menu.slots.size()||player.isSpectator())return;
        var bag=menu.getSlot(slot).getItem();
        if(bag.is(Content.ARTIFACT_BAG))interact(player,bag,()->{net.minecraft.world.item.BundleItem.toggleSelectedItem(bag,selected);return true;});
    }
    private static void tick(MinecraftServer server){
        var sessions=SESSIONS.computeIfAbsent(server,ignored->new HashMap<>());
        for(var player:server.getPlayerList().getPlayers()){
            if(!carriesBag(player)){
                var previous=sessions.remove(player.getUUID());
                if(previous!=null){
                    if(previous.player!=null&&previous.player!=player)ArtifactPassives.refresh(previous.player,List.of(),false);
                    ArtifactPassives.refresh(player,List.of(),false);
                }
                restoreLoadedHealth(player,true);
                continue;
            }
            var session=sessions.computeIfAbsent(player.getUUID(),ignored->new Session(storage(player)));
            if(session.player!=player||session.revision!=session.storage.revision){
                if(session.player!=null&&session.player!=player)ArtifactPassives.refresh(session.player,List.of(),false);
                contents(player);
                ArtifactPassives.refresh(player,session.storage.items(),true);
                session.player=player;session.revision=session.storage.revision;
                publish(player);
                player.containerMenu.broadcastFullState();
            }
            restoreLoadedHealth(player,true);
        }
    }
    public static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(ArtifactBags::tick);
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->joined(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            VIEWS.remove(handler.player.getUUID());
            var sessions=SESSIONS.get(server);var previous=sessions==null?null:sessions.remove(handler.player.getUUID());
            if(previous!=null&&previous.player!=null&&previous.player!=handler.player)
                ArtifactPassives.refresh(previous.player,List.of(),false);
            // The outgoing player's Health may still be saved by native disconnect handling.
            // Its transient modifiers die with the entity; removing them here clips saved HP.
            LOADED_HEALTH.remove(handler.player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{SESSIONS.remove(server);VIEWS.clear();LOADED_HEALTH.clear();});
    }
}
