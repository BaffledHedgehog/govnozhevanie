package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Player-local weather and event-driven, resumable conversion of loaded old chunks. */
public final class WorldDecay {
    static final AttachmentType<Boolean> WATER_CONVERTED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("world_decay_water_v1"), Codec.BOOL);
    private static final Map<ServerLevel, LinkedHashMap<Long, WaterJob>> WATER = new IdentityHashMap<>();
    private WorldDecay() {}

    public record Context(boolean enabled, long seed, int originX, int originZ, int minY, int maxY) {
        public double distance(double x, double z) { return WorldDecayRules.distance(x,z,originX,originZ); }
    }
    public interface RegionContext { Context gv2$context(); }

    public static boolean applies(Level level) { return level.dimension().equals(Level.OVERWORLD); }
    public static Context context(LevelAccessor access) {
        if(access instanceof RegionContext cached && cached.gv2$context()!=null)return cached.gv2$context();
        ServerLevel level = access instanceof ServerLevel server ? server
                : access instanceof WorldGenRegion region ? region.getLevel() : null;
        if (level == null) return new Context(false,0,0,0,access.getMinY(),access.getMaxY());
        var spawn=level.getServer().overworld().getRespawnData().pos();
        return new Context(applies(level),level.getSeed(),spawn.getX(),spawn.getZ(),level.getMinY(),level.getMaxY());
    }
    public static double distance(ServerLevel level, double x, double z) { return context(level).distance(x,z); }

    public static void initialize() {
        ServerChunkEvents.CHUNK_LOAD.register((level,chunk,generated)->queueWater(level,chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((level,chunk)->{
            var jobs=WATER.get(level);if(jobs!=null){jobs.remove(chunk.getPos().pack());if(jobs.isEmpty())WATER.remove(level);}
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->WATER.clear());
        ServerTickEvents.END_LEVEL_TICK.register(level->{
            if(level.getServer().getPlayerList().getPlayerCount()==0)return;
            migrateWater(level);
            if(applies(level))tickMeteors(level);
        });
    }

    public static BlockState replaceWater(Context context, BlockPos pos, BlockState state) {
        return replaceWater(context,pos.getX(),pos.getZ(),state);
    }
    public static BlockState replaceWater(Context context,int x,int z,BlockState state) {
        if(!context.enabled() || !state.getFluidState().is(FluidTags.WATER)
                || !WorldDecayRules.lavaWater(context.distance(x,z)))return state;
        if(state.is(Blocks.WATER))return Blocks.LAVA.defaultBlockState().setValue(BlockStateProperties.LEVEL,
                state.getValue(BlockStateProperties.LEVEL));
        return Blocks.LAVA.defaultBlockState();
    }

    public static void queueWater(ServerLevel level, LevelChunk chunk) {
        if(!applies(level) || Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(WATER_CONVERTED)))return;
        Context context=context(level);
        int x=chunk.getPos().getMinBlockX(),z=chunk.getPos().getMinBlockZ();
        double farthest=0;for(int dx:new int[]{0,15})for(int dz:new int[]{0,15})farthest=Math.max(farthest,context.distance(x+dx,z+dz));
        if(!WorldDecayRules.lavaWater(farthest))return;
        WATER.computeIfAbsent(level,unused->new LinkedHashMap<>()).putIfAbsent(chunk.getPos().pack(),new WaterJob(chunk,context));
    }

    public static boolean waterMigrationPending(ServerLevel level, BlockPos pos) {
        var jobs=WATER.get(level);return jobs!=null && jobs.containsKey(ChunkPos.pack(pos.getX()>>4,pos.getZ()>>4));
    }

    static void migrateWater(ServerLevel level) {
        var jobs=WATER.get(level);if(jobs==null || jobs.isEmpty())return;
        var iterator=jobs.values().iterator();WaterJob job=iterator.next();
        int inspected=0,changed=0;
        while(job.section<job.chunk.getSections().length && inspected<4096 && changed<512){
            var section=job.chunk.getSection(job.section);
            if(job.index==0 && !section.maybeHas(state->state.getFluidState().is(FluidTags.WATER))){job.section++;continue;}
            int index=job.index++,x=index&15,z=(index>>4)&15,y=(index>>8)&15;
            BlockState old=section.getBlockState(x,y,z);inspected++;
            if(old.getFluidState().is(FluidTags.WATER)){
                var pos=new BlockPos(job.chunk.getPos().getMinBlockX()+x,job.chunk.getMinY()+job.section*16+y,job.chunk.getPos().getMinBlockZ()+z);
                var replacement=replaceWater(job.context,pos,old);
                if(replacement!=old){
                    level.setBlock(pos,replacement,2);
                    // Finish the chunk before letting lava mix with water still in the conversion queue.
                    level.scheduleTick(pos,replacement.getFluidState().getType(),job.chunk.getSections().length*8+32);
                    changed++;
                }
            }
            if(job.index==4096){job.index=0;job.section++;}
        }
        if(job.section==job.chunk.getSections().length){
            ((AttachmentTarget)job.chunk).setAttached(WATER_CONVERTED,true);job.chunk.markUnsaved();iterator.remove();
            if(jobs.isEmpty())WATER.remove(level);
        }
    }

    private static void tickMeteors(ServerLevel level) {
        var visited=new HashSet<Long>();
        for(var player:level.players()){
            if(player.isSpectator() || !visited.add(player.chunkPosition().pack()))continue;
            double distance=distance(level,player.getX(),player.getZ());
            if(level.getRandom().nextDouble()>=WorldDecayRules.meteorProbability(distance))continue;
            spawnMeteor(level,player.chunkPosition());
        }
    }

    static LargeFireball spawnMeteor(ServerLevel level,ChunkPos chunk){
        LargeFireball fireball=new LargeFireball(net.minecraft.world.entity.EntityTypes.FIREBALL,level);
        ((dev.govnoshevanie2.mixin.WorldDecayEnvironmentMixin.MeteorPower)fireball).gv2$power(250);
        fireball.setPos(chunk.getMinBlockX()+level.getRandom().nextDouble()*16,level.getMaxY()-8,chunk.getMinBlockZ()+level.getRandom().nextDouble()*16);
        fireball.setDeltaMovement(0,-1,0);level.addFreshEntity(fireball);return fireball;
    }

    private static final class WaterJob {
        final LevelChunk chunk;final Context context;int section,index;
        WaterJob(LevelChunk chunk,Context context){this.chunk=chunk;this.context=context;}
    }
}
