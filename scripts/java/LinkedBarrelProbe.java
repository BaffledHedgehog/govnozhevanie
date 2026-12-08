package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Native shared-container regressions, including a real piston and native inventory packets. */
public final class LinkedBarrelProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    final List<ServerPlayer> actors = new ArrayList<>();
    final List<net.minecraft.world.entity.decoration.ItemFrame> frames = new ArrayList<>();
    final Set<UUID> foreign = new HashSet<>();
    final BlockPos aPos = new BlockPos(4,275,4), bPos = new BlockPos(12,275,4);
    final AABB area = new AABB(1,272,1,16,279,12);
    ServerLevel level; MinecraftServer server; boolean done, forced, movingSeen; int phase, age;
    UUID endpoint; LinkedBarrelBlockEntity a, b;
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s; level = s.overworld(); forced = level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));
            if (!forced) level.setChunkForced(0,0,true);
            ServerTickEvents.END_SERVER_TICK.register(ignored -> { if (!done) tick(); });
        });
    }
    void tick() { try {
        if (level.getChunkSource().getChunkNow(0,0) == null) return;
        if (phase == 0) { setup(); basic(); frames(); hoppers(); packets(); prepareMove(); phase = 1; return; }
        age++;
        if (level.getBlockEntity(aPos.east()) instanceof PistonMovingBlockEntity) movingSeen = true;
        if (age < 12) return;
        require(movingSeen && level.getBlockEntity(aPos.east()) instanceof LinkedBarrelBlockEntity, "native piston completes linked barrel movement");
        var moved = (LinkedBarrelBlockEntity)level.getBlockEntity(aPos.east());
        require(moved.endpoint.equals(endpoint) && moved.getItem(0).getCount() == 47 && b.getItem(0) == moved.getItem(0), "piston preserves one shared stock and endpoint identity");
        require(LinkedBarrels.data(level).byEndpoint.get(endpoint).positions.get(endpoint) == aPos.east().asLong(), "beam endpoint follows the completed piston movement");
        level.setBlock(aPos.east(), Blocks.AIR.defaultBlockState(), 3);
        require(b.getItem(0).getCount() == 47 && drops(Items.EMERALD) == 0, "breaking one endpoint keeps all contents in survivor");
        level.setBlock(bPos, Blocks.AIR.defaultBlockState(), 3);
        b.preRemoveSideEffects(bPos, Content.LINKED_BARREL.defaultBlockState());
        require(drops(Items.EMERALD) == 47 && !LinkedBarrels.data(level).byEndpoint.containsKey(endpoint), "last endpoint drops contents exactly once despite repeated removal callback");
        breakOpenMenus();
        placementAndRelink();
        finish(null);
    } catch (Throwable error) { error.printStackTrace(); finish(error); } }
    void setup() {
        for (int x=2;x<=14;x++) for (int z=2;z<=10;z++) for (int y=274;y<=276;y++) {
            var pos = new BlockPos(x,y,z); if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos)!=null) throw new AssertionError("occupied fixture " + pos);
            saved.put(pos, level.getBlockState(pos));
        }
        for (var item : level.getEntitiesOfClass(ItemEntity.class, area)) foreign.add(item.getUUID());
        a = barrel(aPos); b = barrel(bPos);
    }
    LinkedBarrelBlockEntity barrel(BlockPos pos) { level.setBlock(pos, Content.LINKED_BARREL.defaultBlockState(),3); return (LinkedBarrelBlockEntity)level.getBlockEntity(pos); }
    void basic() {
        var named = new ItemStack(Content.LINKED_BARREL_ITEM);
        var title = net.minecraft.network.chat.Component.literal("GV2 shared barrel name");
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, title); a.applyComponentsFromItemStack(named);
        var blockLoot = Block.getDrops(a.getBlockState(), level, aPos, a);
        require(blockLoot.size() == 1 && blockLoot.getFirst().is(Content.LINKED_BARREL_ITEM)
                        && a.getCustomName() != null && a.getCustomName().equals(blockLoot.getFirst().get(net.minecraft.core.component.DataComponents.CUSTOM_NAME)),
                "native block loot preserves a renamed barrel without copying its shared stock: expected=" + a.getCustomName() + ", actual="
                        + (blockLoot.isEmpty() ? "no loot" : blockLoot.getFirst().get(net.minecraft.core.component.DataComponents.CUSTOM_NAME)));
        var recipe = (CraftingRecipe)level.recipeAccess().byKey(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Govnoshevanie2.id("linked_barrel"))).orElseThrow().value();
        var input = CraftingInput.of(3,1,List.of(new ItemStack(Content.LASER_EXCHANGER_ITEM), new ItemStack(Items.BARREL), new ItemStack(Content.LASER_EXCHANGER_ITEM)));
        require(recipe.matches(input,level) && recipe.assemble(input).is(Content.LINKED_BARREL_ITEM) && recipe.assemble(input).getCount()==2, "native recipe uses two exchangers around one barrel and yields two barrels");
        a.setItem(0,new ItemStack(Items.DIAMOND,33)); b.setItem(0,new ItemStack(Items.GOLD_INGOT,64));
        require(LinkedBarrels.connect(level,a,b), "two occupied unlinked barrels connect without losing stock");
        require(a.getItem(0)==b.getItem(0) && a.countItem(Items.DIAMOND)==33 && b.countItem(Items.GOLD_INGOT)==64, "both endpoints use the identical authoritative item stack");
        require(!LinkedBarrels.connect(level,a,b), "repeated connect cannot duplicate the shared inventory");
        var ops=RegistryOps.create(JsonOps.INSTANCE,level.registryAccess());
        var encoded=LinkedBarrels.Data.CODEC.encodeStart(ops,LinkedBarrels.data(level)).getOrThrow();
        var decoded=LinkedBarrels.Data.CODEC.parse(ops,encoded).getOrThrow();
        require(decoded.byEndpoint.get(a.endpoint)==decoded.byEndpoint.get(b.endpoint) && decoded.byEndpoint.get(a.endpoint).items.getFirst().getCount()==33, "saved-data round trip preserves exactly one inventory for both endpoints");
        var snapshot=a.saveWithFullMetadata(level.registryAccess());
        require(snapshot.contains("endpoint") && !snapshot.contains("Items"), "block and piston NBT contain endpoint identity but no duplicate inventory");
        var c=barrel(new BlockPos(12,275,8));
        a.clearContent(); for(int i=0;i<27;i++) { a.setItem(i,new ItemStack(Items.DIAMOND,64)); c.setItem(i,new ItemStack(Items.GOLD_INGOT,64)); }
        // A linked barrel cannot accept a third endpoint; two full singles also cannot overfill.
        require(!LinkedBarrels.connect(level,a,c) && a.countItem(Items.DIAMOND)==1728 && c.countItem(Items.GOLD_INGOT)==1728, "third endpoint rejected without altering either inventory");
        c.clearContent(); level.setBlock(c.getBlockPos(),Blocks.AIR.defaultBlockState(),3);
        var d=barrel(new BlockPos(12,275,8)); var e=barrel(new BlockPos(8,275,8));
        for(int i=0;i<27;i++) { d.setItem(i,new ItemStack(Items.DIAMOND,64)); e.setItem(i,new ItemStack(Items.GOLD_INGOT,64)); }
        require(!LinkedBarrels.connect(level,d,e) && d.countItem(Items.DIAMOND)==1728 && e.countItem(Items.GOLD_INGOT)==1728,"overfull merge rejected transactionally");
        d.clearContent();e.clearContent();level.setBlock(d.getBlockPos(),Blocks.AIR.defaultBlockState(),3);level.setBlock(e.getBlockPos(),Blocks.AIR.defaultBlockState(),3);a.clearContent();
    }
    void frames() {
        a.setItem(0,new ItemStack(Items.IRON_INGOT,64));
        for(var pos:List.of(aPos,bPos)) {
            var frame = new net.minecraft.world.entity.decoration.ItemFrame(level,pos.north(),Direction.NORTH);
            require(frame.survives() && level.addFreshEntity(frame),"unloading frame attaches to a linked endpoint");
            frames.add(frame); UnloadingFrames.mark(frame);
            ((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)frame).setAttached(UnloadingFrameItem.NEXT_WORK,level.getGameTime());
            UnloadingFrames.tick(frame);
        }
        require(a.isEmpty() && b.isEmpty() && drops(Items.IRON_INGOT)==64,"two unloading frames exhaust one shared stack without duplicate drops");
        for(var frame:frames) frame.discard(); frames.clear(); clearDrops();
    }
    void hoppers() {
        a.setItem(0,new ItemStack(Items.COPPER_INGOT,64));
        level.setBlock(aPos.below(),Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.DOWN),3);
        level.setBlock(bPos.below(),Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.DOWN),3);
        var first=(HopperBlockEntity)level.getBlockEntity(aPos.below()); var second=(HopperBlockEntity)level.getBlockEntity(bPos.below());
        for(int n=0;n<64;n++) { HopperBlockEntity.suckInItems(level,first); HopperBlockEntity.suckInItems(level,second); }
        require(a.isEmpty() && first.countItem(Items.COPPER_INGOT)+second.countItem(Items.COPPER_INGOT)==64,"native hoppers on both endpoints conserve all 64 items");
        first.clearContent();second.clearContent(); level.setBlock(aPos.below(),Blocks.AIR.defaultBlockState(),3);level.setBlock(bPos.below(),Blocks.AIR.defaultBlockState(),3);
        ItemStack offered=new ItemStack(Items.REDSTONE,64);
        var leftover=HopperBlockEntity.addItem(null,a,offered,Direction.DOWN);
        require(leftover.isEmpty() && b.countItem(Items.REDSTONE)==64,"native hopper insertion is immediately visible at the remote endpoint");a.clearContent();
    }
    ServerPlayer actor(String name,BlockPos pos) {
        var profile=new GameProfile(UUID.randomUUID(),name); ProbeActors.create(level,profile).discard();
        var player=new ServerPlayer(server,level,profile,ClientInformation.createDefault());new ProbePackets(player); player.initInventoryMenu();
        server.getPlayerList().getPlayers().add(player);level.addNewPlayer(player);player.setPos(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5); actors.add(player);return player;
    }
    void packets() {
        var p=actor("GV2BarrelA",aPos);var q=actor("GV2BarrelB",bPos);
        a.setItem(0,new ItemStack(Items.NETHERITE_INGOT,64));p.openMenu(a);q.openMenu(b);
        var m=p.containerMenu;var n=q.containerMenu;
        var packet=new net.minecraft.network.protocol.game.ServerboundContainerClickPacket(m.containerId,m.getStateId(),(short)0,(byte)0,ContainerInput.PICKUP,new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(),net.minecraft.network.HashedStack.EMPTY);
        var packet2=new net.minecraft.network.protocol.game.ServerboundContainerClickPacket(n.containerId,n.getStateId(),(short)0,(byte)0,ContainerInput.PICKUP,new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(),net.minecraft.network.HashedStack.EMPTY);
        p.connection.handleContainerClick(packet);q.connection.handleContainerClick(packet2);
        require(a.isEmpty() && m.getCarried().getCount()==64 && n.getCarried().isEmpty(),"simultaneous native client clicks cannot pick up the same remote stack twice");
        p.connection.handleContainerClick(packet);q.connection.handleContainerClick(packet2);
        int total=a.countItem(Items.NETHERITE_INGOT)+m.getCarried().getCount()+n.getCarried().getCount();
        require(total==64,"replayed stale client predictions still conserve shared stock");
        m.setCarried(ItemStack.EMPTY);n.setCarried(ItemStack.EMPTY);a.clearContent();p.closeContainer();q.closeContainer();
    }
    void prepareMove() {
        a.setItem(0,new ItemStack(Items.EMERALD,47));endpoint=a.endpoint;
        var p=actors.getFirst();p.openMenu(a);
        level.setBlock(aPos.west(),Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST),3);
        level.setBlock(aPos.west().below(),Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
        require(level.getBlockState(aPos.west()).triggerEvent(level,aPos.west(),0,Direction.EAST.get3DDataValue()),"native piston accepts filled linked barrel");
        require(p.containerMenu==p.inventoryMenu,"piston closes the old endpoint menu before moving its identity");
    }
    void breakOpenMenus() {
        clearDrops(); level.setBlock(aPos.west().below(),Blocks.AIR.defaultBlockState(),3);
        level.setBlock(aPos.west(),Blocks.AIR.defaultBlockState(),3);level.setBlock(aPos,Blocks.AIR.defaultBlockState(),3);
        a=barrel(aPos);b=barrel(bPos);require(LinkedBarrels.connect(level,a,b),"open-menu break fixture links normally");
        a.setItem(0,new ItemStack(Items.EMERALD,37));var p=actors.get(0);var q=actors.get(1);
        p.setPos(aPos.getX()+.5,aPos.getY()+.5,aPos.getZ()+.5);q.setPos(bPos.getX()+.5,bPos.getY()+.5,bPos.getZ()+.5);
        p.openMenu(a);q.openMenu(b);var old=p.containerMenu;
        require(old!=p.inventoryMenu&&q.containerMenu!=q.inventoryMenu,"both endpoints have live native viewers before a break");
        level.setBlock(aPos,Blocks.AIR.defaultBlockState(),3);
        require(level.getBlockState(aPos).isAir()&&level.getBlockEntity(aPos)==null
                        &&p.containerMenu==p.inventoryMenu&&q.containerMenu==q.inventoryMenu&&b.countItem(Items.EMERALD)==37&&drops(Items.EMERALD)==0,
                "closing live viewers during removal cannot resurrect the broken barrel or duplicate its contents");
        p.connection.handleContainerClick(new net.minecraft.network.protocol.game.ServerboundContainerClickPacket(old.containerId,old.getStateId(),(short)0,(byte)0,
                ContainerInput.PICKUP,new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(),net.minecraft.network.HashedStack.EMPTY));
        require(b.countItem(Items.EMERALD)==37&&p.getInventory().countItem(Items.EMERALD)==0,"stale client packet cannot access the removed endpoint's old menu");
        q.openMenu(b);level.setBlock(bPos,Blocks.AIR.defaultBlockState(),3);
        require(level.getBlockState(bPos).isAir()&&level.getBlockEntity(bPos)==null&&q.containerMenu==q.inventoryMenu&&drops(Items.EMERALD)==37,
                "last endpoint with an open menu stays destroyed and drops its shared stock once");
    }
    void placementAndRelink() {
        clearDrops();var p=actors.getFirst();a=barrel(aPos);b=barrel(bPos);
        var item=new ItemStack(Content.LINKED_BARREL_ITEM);
        Content.LINKED_BARREL.setPlacedBy(level,aPos,a.getBlockState(),p,item);
        Content.LINKED_BARREL.setPlacedBy(level,bPos,b.getBlockState(),p,item);
        a.setItem(0,new ItemStack(Items.EMERALD,13));
        require(b.countItem(Items.EMERALD)==13&&a.getItem(0)==b.getItem(0),
                "two native player-placement callbacks automatically establish a shared inventory");
        p.setPos(aPos.getX()+.5,aPos.getY()+.5,aPos.getZ()+.5);p.setShiftKeyDown(true);
        try { require(p.gameMode.destroyBlock(aPos),"native shift-break destroys a linked endpoint"); }
        finally { p.setShiftKeyDown(false); }
        require(level.getBlockState(aPos).isAir()&&b.countItem(Items.EMERALD)==13&&drops(Items.EMERALD)==0,
                "native shift-break retains all shared contents in the partner");
        var replacement=barrel(aPos.east());
        Content.LINKED_BARREL.setPlacedBy(level,aPos.east(),replacement.getBlockState(),p,item);
        require(replacement.getItem(0)==b.getItem(0)&&replacement.countItem(Items.EMERALD)==13,
                "shift-break restores the partner marker so the next placement reconnects to it");
    }
    int drops(Item item) { return level.getEntitiesOfClass(ItemEntity.class,area).stream().filter(e->!foreign.contains(e.getUUID())&&e.getItem().is(item)).mapToInt(e->e.getItem().getCount()).sum(); }
    void clearDrops() { for(var e:level.getEntitiesOfClass(ItemEntity.class,area))if(!foreign.contains(e.getUUID()))e.discard(); }
    void require(boolean good,String label) { if(!good)throw new AssertionError(label);checks.add(label); }
    void finish(Throwable failure) {
        if(done)return;done=true;
        try {
            for(var p:actors){p.containerMenu.setCarried(ItemStack.EMPTY);p.closeContainer();p.getInventory().clearContent();server.getPlayerList().getPlayers().remove(p);p.discard();}
            for(var f:frames)f.discard();
            for(var pos:saved.keySet())if(level.getBlockEntity(pos) instanceof Container c)c.clearContent();
            for(var entry:saved.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
            clearDrops();if(!forced)level.setChunkForced(0,0,false);
        }catch(Throwable cleanup){if(failure==null)failure=cleanup;cleanup.printStackTrace();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));}catch(Exception e){e.printStackTrace();}
    }
}
