package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native clock, packet-only targets, held input and six loot routes; no player commands. */
public final class PhantomMiningProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private ServerLevel world;private ServerPlayer player;private ProbePackets packets;
    private net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock;
    private long originalTime,baseTime;private int age,stage,miningTicks;private boolean forced,done;
    private final PhantomMining.Kind[] kinds={PhantomMining.Kind.SUN,PhantomMining.Kind.DAY,PhantomMining.Kind.MOON,PhantomMining.Kind.NIGHT,PhantomMining.Kind.AIR,PhantomMining.Kind.END,PhantomMining.Kind.AIR};
    private final List<ItemEntity> drops=new ArrayList<>();
    private BlockPos stone;private net.minecraft.world.level.block.state.BlockState oldStone;
    private boolean endForced;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            world=server.overworld();clock=world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
            originalTime=world.getDefaultClockTime();baseTime=(Math.floorDiv(originalTime,24000)+1)*24000;
            forced=!world.getForceLoadedChunks().contains(0);if(forced)world.setChunkForced(0,0,true);
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("early stop"));});
    }
    private void tick(MinecraftServer server){
        if(done || ++age<40)return;
        try{
            if(age>900)throw new AssertionError("timeout at "+stage);
            if(player==null){
                world.getChunk(0,0);newPlayer(world);world.clockManager().setTotalTicks(clock,baseTime+6000);
                player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.PHANTOM_PICKAXE));
                stone=new BlockPos(9,100,8);oldStone=world.getBlockState(stone);world.setBlock(stone,Blocks.STONE.defaultBlockState(),3);
                for(var mode:List.of(GameType.SURVIVAL,GameType.CREATIVE)){
                    player.setGameMode(mode);
                    packets.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,stone,Direction.UP,1));
                    require(world.getBlockState(stone).is(Blocks.STONE),"phantom pickaxe cannot break a real stone block in "+mode);
                }
                player.setGameMode(GameType.SURVIVAL);world.setBlock(stone,oldStone,3);
                require(Content.AIR_BLOCK_ITEM.getDefaultInstance().getMaxStackSize()==64,"air loot stacks to64");
                require(player.getMainHandItem().getMaxDamage()==67,"phantom pickaxe has exactly 67 durability");
                require(Content.SUN_BLOCK.defaultBlockState().getBlock() instanceof TexturedBlock && !Content.SUN_BLOCK.defaultBlockState().hasBlockEntity(),"sun and moon use ordinary full cubes without block entities");
                require(Content.END_SKY_BLOCK.defaultBlockState().getDestroySpeed(world,stone)==0 && Content.DAY_SKY_BLOCK.defaultBlockState().getDestroySpeed(world,stone)==0 && Content.NIGHT_SKY_BLOCK.defaultBlockState().getDestroySpeed(world,stone)==0,"decorative sky blocks have zero hardness");
                require(world.recipeAccess().byKey(net.minecraft.resources.ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id("phantom_pickaxe"))).isPresent(),"native phantom pickaxe crafting recipe loads");
                startCase();return;
            }
            PhantomMining.punch(player);PhantomMining.tick(player);
            if(++miningTicks<MINE_DURATION())return;
            var kind=kinds[stage];var at=player.getEyePosition().add(player.getLookAngle().scale(kind==PhantomMining.Kind.AIR?4:200));
            var found=player.level().getEntitiesOfClass(ItemEntity.class,new AABB(at,at).inflate(.5),e->e.getItem().is(kind.item()));
            require(found.size()==1,"exactly one "+kind+" drop appears at look distance "+(kind==PhantomMining.Kind.AIR?4:200)+", found="+found.size());
            drops.addAll(found);for(var e:found){require(e.getItem().getCount()==1,"one item per completed phantom mining cycle");e.discard();}
            if(stage==6)require(player.getMainHandItem().isEmpty(),"the67th successful use breaks the pickaxe after awarding its final drop");
            else require(player.getMainHandItem().getDamageValue()==(stage<5?stage+1:1),"successful mining consumes exactly one durability");
            if(kind==PhantomMining.Kind.SUN)require(PhantomMining.sunHidden(world),"sun is hidden for all viewers after successful mining");
            if(kind==PhantomMining.Kind.MOON)require(PhantomMining.moonHidden(world),"moon is hidden for all viewers after successful mining");
            abort();
            if(++stage==kinds.length){finish(null);return;}
            if(stage==2){world.clockManager().setTotalTicks(clock,baseTime+18000);require(!PhantomMining.sunHidden(world),"sun returns when night begins");}
            if(stage==4){world.clockManager().setTotalTicks(clock,baseTime+24000);require(!PhantomMining.moonHidden(world),"moon returns when day begins");player.setPos(8.5,300,8.5);}
            if(stage==5){
                player.discard();PhantomSkyPresentation.clear(player);
                var end=server.getLevel(Level.END);endForced=!end.getForceLoadedChunks().contains(0);if(endForced)end.setChunkForced(0,0,true);end.getChunk(0,0);newPlayer(end);
            }
            if(stage==6)player.getMainHandItem().setDamageValue(66);
            startCase();
        }catch(Throwable failure){finish(failure);}
    }
    private int MINE_DURATION(){return PhantomMining.MINE_TICKS;}
    private void newPlayer(ServerLevel level){
        player=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2PhantomPick"));packets=new ProbePackets(player);player.initInventoryMenu();player.setGameMode(GameType.SURVIVAL);player.setPos(8.5,level.dimension()==Level.END?100:280,8.5);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.PHANTOM_PICKAXE));
    }
    private void startCase(){
        player.setYRot(0);player.setXRot(kinds[stage]==PhantomMining.Kind.AIR?0:-90);miningTicks=0;
        require(PhantomMining.target(player)==kinds[stage],"view selects "+kinds[stage]+", actual="+PhantomMining.target(player));
        PhantomMining.punch(player);
        var target=BlockPos.containing(player.getEyePosition().add(player.getLookAngle().scale(4)));
        require(player.level().getBlockState(target).isAir(),"mining target never changes real world blocks");
        require(packets.sent.stream().anyMatch(p->p instanceof ClientboundBlockUpdatePacket b && b.getPos().equals(target) && b.getBlockState().is(Blocks.LIGHT)),"client receives collision-free light-zero target");
        packets.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,target,Direction.DOWN,2));
    }
    private void abort(){
        var target=BlockPos.containing(player.getEyePosition().add(player.getLookAngle().scale(4)));
        packets.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,target,Direction.DOWN,3));
        if(!player.getMainHandItem().is(Content.PHANTOM_PICKAXE))PhantomMining.tick(player);
        require(player.level().getBlockState(target).isAir(),"abort leaves only original air on server");
    }
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void finish(Throwable failure){
        if(done)return;done=true;
        try{
            if(player!=null){abort();PhantomSkyPresentation.clear(player);player.discard();}
            for(var drop:drops)drop.discard();
            if(world!=null){if(stone!=null&&oldStone!=null)world.setBlock(stone,oldStone,3);world.clockManager().setTotalTicks(clock,originalTime);PhantomMining.sunHidden(world);PhantomMining.moonHidden(world);
                if(forced)world.setChunkForced(0,0,false);var end=world.getServer().getLevel(Level.END);if(endForced)end.setChunkForced(0,0,false);}
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));
        }catch(Exception error){throw new RuntimeException(error);}
    }
}
