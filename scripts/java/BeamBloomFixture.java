package dev.govnoshevanie2;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Disposable real-render fixture with a test-only identity chain for before/after bloom captures. */
public final class BeamBloomFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.beamWork"));
    private final List<BlockPos> blocks=new ArrayList<>(),wall=new ArrayList<>();
    private ServerPlayer viewer;private int ticks;private boolean prepared,active,covered,cleared,wave;
    private final List<net.minecraft.world.level.ChunkPos> forced=new ArrayList<>();
    private WorldBeam exchange;private MinerLaser miner;
    private CrimsonCircle circle;private net.minecraft.world.entity.monster.skeleton.WitherSkeleton circleOwner;private int circleTicks;
    private CrimsonWitherSkeleton.State casting;private int castTicks;
    private boolean oceanPrepared,horizonNoonPrepared,horizonSunsetPrepared;
    public void onInitialize(){
        PolymerResourcePackUtils.addModAssets("gv2_beam_probe");
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{if(handler.player.getGameProfile().name().equals("GV2BloomTest")){viewer=handler.player;ticks=0;}});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{if(viewer==handler.player)server.execute(this::cleanup);});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(Files.exists(WORK.resolve("stop.flag"))){server.halt(false);return;}
            if(viewer==null||viewer.isRemoved())return;
            if(!prepared&&++ticks>120){
                var level=viewer.level();server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"weather clear 1000000");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"gamerule minecraft:advance_time false");
                viewer.setGameMode(GameType.CREATIVE);viewer.getAbilities().flying=true;viewer.onUpdateAbilities();
                viewer.getInventory().clearContent();viewer.inventoryMenu.broadcastFullState();viewer.teleportTo(level,0,80,0,Set.of(),0,-10,true);
                for(int x=-6;x<=6;x++)for(int y=80;y<=91;y++){var p=new BlockPos(x,y,11);blocks.add(p);level.setBlock(p,Blocks.STONE.defaultBlockState(),3);}
                var red=BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("red_wool"));
                var cyan=BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("cyan_wool"));
                for(int x:new int[]{-4,4})for(int y=80;y<=82;y++){var p=new BlockPos(x,y,3);blocks.add(p);level.setBlock(p,(x<0?red:cyan).defaultBlockState(),3);}
                prepared=true;Files.writeString(WORK.resolve("beam-ready"),"ready");
            }
            if(!prepared)return;
            if(!active&&Files.exists(WORK.resolve("beam-activate"))){
                exchange=new WorldBeam(viewer,true);miner=new MinerLaser(viewer.level(),new BlockPos(-3,84,8));active=true;
                Files.writeString(WORK.resolve("beam-active"),"ready");
            }
            if(exchange!=null)exchange.update(new Vec3(-4,82.5,8.5),new Vec3(4,82.5,8.5));
            if(miner!=null)miner.target(new BlockPos(-3,80,8));
            if(!covered&&Files.exists(WORK.resolve("beam-cover"))){
                for(int x=-4;x<=4;x++)for(int y=80;y<=91;y++){var p=new BlockPos(x,y,5);wall.add(p);viewer.level().setBlock(p,Blocks.STONE.defaultBlockState(),3);}
                covered=true;Files.writeString(WORK.resolve("beam-covered"),"ready");
            }
            if(!cleared&&Files.exists(WORK.resolve("beam-clear"))){
                if(exchange!=null){exchange.close();exchange=null;}if(miner!=null){miner.destroy();miner=null;}
                for(var p:wall)viewer.level().setBlock(p,Blocks.AIR.defaultBlockState(),3);wall.clear();cleared=true;
                Files.writeString(WORK.resolve("beam-cleared"),"ready");
            }
            if(!wave&&Files.exists(WORK.resolve("wave-prepare"))){
                var level=viewer.level();viewer.teleportTo(level,.5,80,.5,Set.of(),0,0,true);
                viewer.setGameMode(GameType.SURVIVAL);viewer.getAbilities().mayfly=true;viewer.getAbilities().flying=true;viewer.onUpdateAbilities();
                for(int z:new int[]{15,55,95,145}){
                    var c=new net.minecraft.world.level.ChunkPos(0,z>>4);forced.add(c);level.setChunkForced(c.x(),c.z(),true);
                    var p=new BlockPos(0,81,z);blocks.add(p);level.setBlock(p,Blocks.IRON_ORE.defaultBlockState(),3);
                }
                for(int x=-3;x<=3;x++)for(int y=80;y<=84;y++){var p=new BlockPos(x,y,8);blocks.add(p);level.setBlock(p,Blocks.STONE.defaultBlockState(),3);}
                viewer.getInventory().setItem(0,new net.minecraft.world.item.ItemStack(Content.RESONATOR));
                viewer.getCooldowns().removeCooldown(Govnoshevanie2.id("resonator"));viewer.inventoryMenu.broadcastFullState();
                wave=true;Files.writeString(WORK.resolve("wave-ready"),"ready");
            }
            if(circleOwner==null&&Files.exists(WORK.resolve("circle-prepare"))){
                viewer.teleportTo(viewer.level(),.5,80,.5,Set.of(),0,15,true);
                circleOwner=net.minecraft.world.entity.EntityTypes.WITHER_SKELETON.create(viewer.level(),net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                circleOwner.setPos(20,80,20);circle=new CrimsonCircle(circleOwner,new Vec3(.5,80.0001,5.5),2);
                Files.writeString(WORK.resolve("circle-ready"),"ready");
            }
            if(circle!=null){
                circle.tick();circleTicks++;
                if(circleTicks==CrimsonCircle.CHARGE_TICKS)Files.writeString(WORK.resolve("circle-burst"),"ready");
                if(circleTicks>CrimsonCircle.CHARGE_TICKS+1){circle.close();circle=null;}
            }
            if(casting==null&&castTicks==0&&Files.exists(WORK.resolve("cast-prepare"))){
                circleOwner.setPos(.5,80,5.5);circleOwner.setTarget(viewer);
                casting=new CrimsonWitherSkeleton.State(circleOwner);casting.target=viewer;casting.activeTicks=1;
            }
            if(casting!=null){
                castTicks++;
                if(castTicks==1||castTicks==11)casting.circle(new CrimsonPatterns.Point(10,5),2,80);
                if(castTicks==11)circleOwner.setPos(1.5,80,5.5);
                casting.tick();
                if(castTicks>=18){casting.close();casting=null;Files.writeString(WORK.resolve("cast-finished"),"ready");}
            }
            if(!oceanPrepared&&Files.exists(WORK.resolve("ocean-prepare"))){
                var level=viewer.level();
                var warm=level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
                        .getOrThrow(net.minecraft.world.level.biome.Biomes.WARM_OCEAN);
                var biomeChunks=new ArrayList<net.minecraft.world.level.chunk.LevelChunk>();
                for(int cx=-1;cx<=0;cx++)for(int cz=-1;cz<=0;cz++){
                    var chunk=level.getChunkSource().getChunkNow(cx,cz);
                    if(chunk==null)throw new AssertionError("ocean fixture chunk not loaded");
                    chunk.fillBiomesFromNoise((x,y,z)->warm);chunk.markUnsaved();biomeChunks.add(chunk);
                }
                // Use the normal chunk packet path so AntiXray binds its serialization context.
                for(var chunk:biomeChunks)viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                        chunk,level.getLightEngine(),null,null));
                for(int x=-4;x<=4;x++)for(int z=-1;z<=9;z++){
                    place(level,new BlockPos(x,79,z),Blocks.GLASS);
                    for(int y=80;y<=86;y++)if(x==-4||x==4||z==-1||z==9||y==86)
                        place(level,new BlockPos(x,y,z),Blocks.GLASS);
                }
                for(int x=-3;x<=3;x++)for(int z=0;z<=8;z++)for(int y=80;y<=85;y++)
                    place(level,new BlockPos(x,y,z),Blocks.WATER);
                for(int x:new int[]{-2,0,2})for(int z:new int[]{3,5,7}){
                    for(int y=80;y<84;y++)place(level,new BlockPos(x,y,z),Blocks.KELP_PLANT);
                    place(level,new BlockPos(x,84,z),Blocks.KELP);
                }
                viewer.setGameMode(GameType.CREATIVE);viewer.getAbilities().flying=true;viewer.onUpdateAbilities();
                viewer.teleportTo(level,.5,81,.5,Set.of(),0,0,true);
                oceanPrepared=true;Files.writeString(WORK.resolve("ocean-ready"),"ready");
            }
            if(!horizonNoonPrepared&&Files.exists(WORK.resolve("horizon-noon-prepare"))){
                var level=viewer.level();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set 6000");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"weather clear 1000000");
                viewer.setGameMode(GameType.CREATIVE);viewer.getAbilities().flying=true;viewer.onUpdateAbilities();
                viewer.getInventory().clearContent();viewer.inventoryMenu.broadcastFullState();
                viewer.teleportTo(level,40.5,85.1,.5,Set.of(),0,0,true);
                horizonNoonPrepared=true;Files.writeString(WORK.resolve("horizon-noon-ready"),"ready");
            }
            if(horizonNoonPrepared&&!horizonSunsetPrepared&&Files.exists(WORK.resolve("horizon-sunset-prepare"))){
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set 12000");
                viewer.teleportTo(viewer.level(),40.5,85.1,.5,Set.of(),0,0,true);
                horizonSunsetPrepared=true;Files.writeString(WORK.resolve("horizon-sunset-ready"),"ready");
            }
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private void cleanup(){
        if(casting!=null){casting.close();casting=null;}
        if(circle!=null){circle.close();circle=null;}if(circleOwner!=null)circleOwner.discard();
        if(exchange!=null){exchange.close();exchange=null;}if(miner!=null){miner.destroy();miner=null;}
        if(viewer!=null){for(var p:wall)viewer.level().setBlock(p,Blocks.AIR.defaultBlockState(),3);for(var p:blocks)viewer.level().setBlock(p,Blocks.AIR.defaultBlockState(),3);for(var c:forced)viewer.level().setChunkForced(c.x(),c.z(),false);}
        wall.clear();blocks.clear();viewer=null;
    }
    private void place(net.minecraft.server.level.ServerLevel level,BlockPos pos,net.minecraft.world.level.block.Block block){
        blocks.add(pos);level.setBlock(pos,block.defaultBlockState(),3);
    }
}
