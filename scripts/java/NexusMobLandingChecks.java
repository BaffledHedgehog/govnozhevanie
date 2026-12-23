package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Native placement regressions, reusable in an ordinary fixture and a real Nexus level. */
public final class NexusMobLandingChecks {
    private NexusMobLandingChecks(){}
    public static void run(ServerLevel level,Vec3 at,List<String> checks){
        int x=(int)Math.floor(at.x),z=(int)Math.floor(at.z),y=Math.min(level.getMaxY()-10,(int)Math.floor(at.y));
        var before=new LinkedHashMap<BlockPos,BlockState>();var owned=new ArrayList<Entity>();
        var center=new BlockPos(x,y,z);var air=new Vec3(x+.5,y+6,z+.5);
        try{
            for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)for(int dy=-1;dy<=8;dy++){
                var pos=center.offset(dx,dy,dz);
                require(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)!=null,"landing fixture chunk must already be loaded");
                require(level.getBlockEntity(pos)==null,"landing fixture cannot replace block entity");before.put(pos,level.getBlockState(pos));
            }
            for(var pos:before.keySet())level.setBlock(pos,pos.getY()==y?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
            for(var reason:List.of(EntitySpawnReason.NATURAL,EntitySpawnReason.SPAWNER,EntitySpawnReason.TRIAL_SPAWNER,EntitySpawnReason.STRUCTURE,EntitySpawnReason.COMMAND)){
                var cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);owned.add(cow);cow.setPos(air);
                cow.finalizeSpawn(level,level.getCurrentDifficultyAt(center),reason,null);
                double expected=NexusProfile.isNexus(level.dimension())&&reason!=EntitySpawnReason.COMMAND?y+1:air.y;
                require(Math.abs(cow.getY()-expected)<1e-5,"native finalizeSpawn ground placement for "+reason+" expected="+expected+" got="+cow.getY());cow.discard();
            }
            checks.add("Mob landing: native NATURAL/SPAWNER/STRUCTURE finalize paths ground mobs in Nexus; commands and ordinary dimensions preserve native positions");
            var cow=NexusEntitySpawning.create(level,Identifier.withDefaultNamespace("cow"),air,NexusEntitySpawning.profile(level,77));owned.add(cow);
            require(cow instanceof Mob&&Math.abs(cow.getY()-(y+1))<1e-5,"managed factory ground mob reaches loaded terrain");
            cow.setPos(air);
            require(NexusEntitySpawning.prepareManaged(level,cow,Identifier.withDefaultNamespace("cow"))&&Math.abs(cow.getY()-(y+1))<1e-5,"final managed/spawner graph gate corrects position after generation");cow.discard();
            level.setBlock(center,Blocks.STONE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH),2);
            var chicken=EntityTypes.CHICKEN.create(level,EntitySpawnReason.COMMAND);owned.add(chicken);chicken.setPos(x+.25,y+6,z+.25);
            require(NexusMobLanding.settle(level,chicken)&&Math.abs(chicken.getY()-(y+.5))<1e-5,"small mob uses actual lower stair footprint, not unrelated shape.maxY upper step");chicken.discard();
            level.setBlock(center,Blocks.STONE.defaultBlockState(),2);
            for(int height=1;height<=5;height++)for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)level.setBlock(center.offset(dx,height,dz),Blocks.WATER.defaultBlockState(),2);
            var fish=EntityTypes.SALMON.create(level,EntitySpawnReason.COMMAND);owned.add(fish);fish.setPos(x+.5,y+3,z+.5);
            require(NexusMobLanding.settle(level,fish)&&Math.abs(fish.getY()-(y+3))<1e-5,"fresh swimming mob retains actual water position before native fluid flags tick");fish.discard();
            var swimmer=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);owned.add(swimmer);swimmer.setPos(air);
            require(NexusMobLanding.settle(level,swimmer)&&swimmer.getY()>y+5&&swimmer.getY()<y+6,"airborne ground mob enters the water surface instead of teleporting to its bed");swimmer.discard();
            for(int height=1;height<=5;height++)for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)level.setBlock(center.offset(dx,height,dz),Blocks.AIR.defaultBlockState(),2);
            for(var type:List.of(EntityTypes.BLAZE,EntityTypes.BAT)){
                var flyer=type.create(level,EntitySpawnReason.COMMAND);owned.add(flyer);flyer.setPos(air);
                require(NexusMobLanding.settle(level,flyer)&&flyer.position().equals(air),"native flyer retains air height: "+type);flyer.discard();
            }
            var arrow=EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);owned.add(arrow);arrow.setPos(air);
            require(NexusMobLanding.settle(level,arrow)&&arrow.position().equals(air),"nonmob projectile retains requested air coordinates");arrow.discard();
            var vehicle=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);var rider=EntityTypes.CHICKEN.create(level,EntitySpawnReason.COMMAND);owned.add(vehicle);owned.add(rider);
            vehicle.setPos(air);rider.setPos(air);require(rider.startRiding(vehicle,true,false),"native riding fixture attaches");vehicle.positionRider(rider);var ridden=rider.position();
            require(NexusMobLanding.settle(level,rider)&&rider.position().equals(ridden),"mounted ground mob is not detached or lowered separately");
            require(NexusMobLanding.settle(level,vehicle),"ground vehicle lands");vehicle.positionRider(rider);
            require(Math.abs(vehicle.getY()-(y+1))<1e-5&&rider.isPassenger()&&rider.getY()>vehicle.getY(),"passenger remains on its grounded native vehicle");rider.discard();vehicle.discard();
            if(NexusProfile.isNexus(level.dimension())){
                var generated=EntityTypes.COW.create(level,EntitySpawnReason.CHUNK_GENERATION);owned.add(generated);generated.setPos(air);
                level.addWorldGenChunkEntities(java.util.stream.Stream.of(generated));
                require(!generated.isRemoved()&&Math.abs(generated.getY()-(y+1))<1e-5,"native generated-entity integration grounds region-authored mobs in the live Nexus");generated.discard();
            }
            var missing=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);owned.add(missing);missing.setPos(x+16000.5,y+6,z+.5);
            var key=missing.chunkPosition();
            if(level.getChunkSource().getChunkNow(key.x(),key.z())==null){
                require(!NexusMobLanding.settle(level,missing)&&level.getChunkSource().getChunkNow(key.x(),key.z())==null,"missing placement chunk is rejected without loading or generation");
                int queued=NexusMobLanding.pending(level);
                require(!NexusMobLanding.generated(level,missing)&&NexusMobLanding.pending(level)==queued+1,"not-yet-published worldgen entity is deferred instead of discarded");
                NexusMobLanding.tick(level);
                require(!missing.isRemoved()&&level.getChunkSource().getChunkNow(key.x(),key.z())==null,"deferred worldgen landing never loads missing terrain");
                NexusMobLanding.cancelGenerated(level,missing);
            }
            missing.discard();
            checks.add("Mob landing: managed factory/final gate, lower stair footprint, actual water preservation and surface entry, flyers, projectiles, native riding graph, loaded-only refusal"+(NexusProfile.isNexus(level.dimension())?", actual Nexus generated-entity integration":""));
        }finally{
            for(var entity:owned)if(entity!=null)NexusEntitySpawning.discardGraph(entity);
            for(var entry:before.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2);
        }
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
