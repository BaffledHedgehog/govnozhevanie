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
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.*;

/** Twelve persistent owner slots, shared by every bag; stacks never carry contents. */
public final class ArtifactBags {
    public static final int SIZE=12;
    private static final Map<MinecraftServer,Map<UUID,Session>> SESSIONS=new IdentityHashMap<>();
    private ArtifactBags() {}
    static final class Storage extends SavedData {
        static final Codec<Storage> CODEC=ItemStack.OPTIONAL_CODEC.listOf(0,SIZE).fieldOf("items")
                .xmap(Storage::new,Storage::items).codec();
        long revision;
        final SimpleContainer inventory=new SimpleContainer(SIZE) {
            @Override public void setChanged(){super.setChanged();revision++;Storage.this.setDirty();}
            @Override public boolean canPlaceItem(int slot,ItemStack stack){return ArtifactItems.isArtifact(stack)&&stack.getCount()==1;}
        };
        Storage(List<ItemStack> saved){for(int i=0;i<saved.size();i++)inventory.setItem(i,saved.get(i));}
        List<ItemStack> items(){var result=new ArrayList<ItemStack>(SIZE);for(int i=0;i<SIZE;i++)result.add(inventory.getItem(i));return result;}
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
    static void open(ServerPlayer player){
        if(!carriesBag(player))return;
        player.openMenu(new SimpleMenuProvider((id,inventory,ignored)->new ArtifactBagMenu(id,player,storage(player)),
                Component.translatable("text.govnoshevanie2.artifact_bag.title")));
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
                continue;
            }
            var session=sessions.computeIfAbsent(player.getUUID(),ignored->new Session(storage(player)));
            if(session.player!=player||session.revision!=session.storage.revision){
                if(session.player!=null&&session.player!=player)ArtifactPassives.refresh(session.player,List.of(),false);
                ArtifactPassives.refresh(player,session.storage.items(),true);
                session.player=player;session.revision=session.storage.revision;
            }
        }
    }
    public static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(ArtifactBags::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            var sessions=SESSIONS.get(server);var previous=sessions==null?null:sessions.remove(handler.player.getUUID());
            if(previous!=null&&previous.player!=null&&previous.player!=handler.player)
                ArtifactPassives.refresh(previous.player,List.of(),false);
            ArtifactPassives.refresh(handler.player,List.of(),false);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(SESSIONS::remove);
    }
}
