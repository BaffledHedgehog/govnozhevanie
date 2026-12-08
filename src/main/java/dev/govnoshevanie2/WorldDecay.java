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
    static final AttachmentType<Boolean> BEDROCK_REMOVED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("world_decay_bedrock_v1"), Codec.BOOL);
    public static final ScopedValue<Boolean> MIGRATING=ScopedValue.newInstance();
    private static final Map<ServerLevel, LinkedHashMap<Long, WaterJob>> WATER = new IdentityHashMap<>();
    private WorldDecay() {}

    public record Context(boolean enabled, long seed, int originX, int originZ, int minY, int maxY,int seaLevel) {
        public double distance(double x, double z) { return WorldDecayRules.distance(x,z,originX,originZ); }
    }
    public interface RegionContext { Context gv2$context(); }

    public static boolean applies(Level level) { return level.dimension().equals(Level.OVERWORLD); }
    public static Context context(LevelAccessor access) {
        if(access instanceof RegionContext cached && cached.gv2$context()!=null)return cached.gv2$context();
        ServerLevel level = access instanceof ServerLevel server ? server
                : access instanceof WorldGenRegion region ? region.getLevel() : null;
        if (level == null) return new Context(false,0,0,0,access.getMinY(),access.getMaxY(),63);
        var spawn=level.getServer().overworld().getRespawnData().pos();
        return new Context(PhantomTerrainSampler.sourceDimension(level).equals(Level.OVERWORLD),level.getSeed(),spawn.getX(),spawn.getZ(),level.getMinY(),level.getMaxY(),level.getSeaLevel());
    }
    public static double distance(ServerLevel level, double x, double z) { return context(level).distance(x,z); }

    public static void initialize() {
        MeteorExplosions.initialize();
        ServerChunkEvents.CHUNK_LOAD.register((level,chunk,generated)->queueWater(level,chunk));
        ServerChunkEvents.CHUNK_GENERATE.register((level,chunk)->{
            if(PhantomTerrainSampler.isIsolated(level) || !applies(level))return;
            ((AttachmentTarget)chunk).setAttached(WATER_CONVERTED,true);
            ((AttachmentTarget)chunk).setAttached(BEDROCK_REMOVED,true);
            var jobs=WATER.get(level);if(jobs!=null){jobs.remove(chunk.getPos().pack());if(jobs.isEmpty())WATER.remove(level,jobs);}
        });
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
        if(PhantomTerrainSampler.isIsolated(level) || !applies(level) || Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(WATER_CONVERTED))
                && Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(BEDROCK_REMOVED)))return;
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
        if (PhantomTerrainSampler.isIsolated(level)) return;
        var jobs=WATER.get(level);if(jobs==null || jobs.isEmpty())return;
        // A block update can synchronously load another chunk and re-enter queueWater.
        // Never retain an iterator across callbacks into the level.
        WaterJob job=jobs.values().iterator().next();long key=job.chunk.getPos().pack();
        int inspected=0,changed=0;
        while(job.section<job.chunk.getSections().length && inspected<4096 && changed<512){
            var section=job.chunk.getSection(job.section);
            if(job.index==0 && !section.maybeHas(state->state.is(Blocks.BEDROCK) || job.water && state.getFluidState().is(FluidTags.WATER))){job.section++;continue;}
            int index=job.index++,x=index&15,z=(index>>4)&15,y=(index>>8)&15;
            BlockState old=section.getBlockState(x,y,z);inspected++;
            if(old.is(Blocks.BEDROCK) || job.water && old.getFluidState().is(FluidTags.WATER)){
                var pos=new BlockPos(job.chunk.getPos().getMinBlockX()+x,job.chunk.getMinY()+job.section*16+y,job.chunk.getPos().getMinBlockZ()+z);
                var replacement=old.is(Blocks.BEDROCK) && WorldDecayRules.lavaWater(job.context.distance(pos.getX(),pos.getZ()))
                        ?Blocks.AIR.defaultBlockState():replaceWater(job.context,pos,old);
                if(replacement!=old){
                    // Skip native lava onPlace/shape callbacks until the chunk's water is replaced.
                    // Otherwise each cell immediately solidifies against its still-water neighbours,
                    // queues its own fluid tick and floods Ledger before our delayed scheduling.
                    ScopedValue.where(MIGRATING,true).run(()->level.setBlock(pos,replacement,
                            net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                                    | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE
                                    | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE));
                    // Finish the chunk before letting lava mix with water still in the conversion queue.
                    if(!replacement.getFluidState().isEmpty() && needsFluidTick(level,pos,old))
                        level.scheduleTick(pos,replacement.getFluidState().getType(),job.chunk.getSections().length*8+32);
                    changed++;
                    if(WATER.get(level)!=jobs || jobs.get(key)!=job)return;
                }
            }
            if(job.index==4096){job.index=0;job.section++;}
        }
        if(job.section==job.chunk.getSections().length){
            ((AttachmentTarget)job.chunk).setAttached(WATER_CONVERTED,true);
            ((AttachmentTarget)job.chunk).setAttached(BEDROCK_REMOVED,true);
            job.chunk.markUnsaved();jobs.remove(key,job);
            if(jobs.isEmpty())WATER.remove(level,jobs);
        }
    }

    private static boolean needsFluidTick(ServerLevel level,BlockPos pos,BlockState old){
        if(old.is(Blocks.WATER) && old.getValue(BlockStateProperties.LEVEL)!=0)return true;
        for(var direction:net.minecraft.core.Direction.values()){
            if(direction==net.minecraft.core.Direction.UP)continue;
            var adjacent=pos.relative(direction);
            var neighbor=level.getChunkSource().getChunkNow(adjacent.getX()>>4,adjacent.getZ()>>4);
            if(neighbor==null)return true;
            var state=neighbor.getBlockState(adjacent);
            if(state.getFluidState().isEmpty() && (state.isAir() || state.canBeReplaced()))return true;
        }
        return false;
    }

    private static void tickMeteors(ServerLevel level) {
        var context=context(level);
        int radius=level.getServer().getPlayerList().getViewDistance();
        for(var player:level.players()){
            if(player.isSpectator()||!MeteorExplosions.hasCapacity(level))continue;
            double distance=context.distance(player.getX(),player.getZ());
            if(level.getRandom().nextDouble()>=WorldDecayRules.meteorProbability(distance))continue;
            var position=meteorPosition(level,context,player.chunkPosition(),radius,level.getRandom());
            if(position!=null)spawnMeteor(level,position);
        }
    }

    /** Reservoir sampling: one event roll per player, then choose among loaded, valid nearby chunks. */
    static Vec3 meteorPosition(ServerLevel level,Context context,ChunkPos center,int radius,net.minecraft.util.RandomSource random){
        Vec3 selected=null;int candidates=0;
        for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
            int chunkX=center.x()+dx,chunkZ=center.z()+dz;
            if(level.getChunkSource().getChunkNow(chunkX,chunkZ)==null)continue;
            double x=chunkX*16.0+1+random.nextDouble()*14,z=chunkZ*16.0+1+random.nextDouble()*14;
            if(context.distance(x,z)<WorldDecayRules.METEOR_MIN_DISTANCE)continue;
            double y=level.getMaxY()-8;
            if(!level.getWorldBorder().isWithinBounds(BlockPos.containing(x,y,z)))continue;
            if(!level.noCollision(net.minecraft.world.entity.EntityTypes.FIREBALL.getSpawnAABB(x,y,z)))continue;
            if(random.nextInt(++candidates)==0)selected=new Vec3(x,y,z);
        }
        return selected;
    }

    static LargeFireball spawnMeteor(ServerLevel level,Vec3 position){
        if(distance(level,position.x,position.z)<WorldDecayRules.METEOR_MIN_DISTANCE
                || !MeteorExplosions.hasCapacity(level)
                || !level.getWorldBorder().isWithinBounds(BlockPos.containing(position))
                || level.getChunkSource().getChunkNow(net.minecraft.util.Mth.floor(position.x)>>4,net.minecraft.util.Mth.floor(position.z)>>4)==null
                || !level.noCollision(net.minecraft.world.entity.EntityTypes.FIREBALL.getSpawnAABB(position.x,position.y,position.z)))return null;
        LargeFireball fireball=new LargeFireball(net.minecraft.world.entity.EntityTypes.FIREBALL,level);
        ((dev.govnoshevanie2.mixin.WorldDecayEnvironmentMixin.MeteorPower)fireball).gv2$power(250);
        MeteorExplosions.mark(fireball);
        fireball.setPos(position);
        fireball.setDeltaMovement(0,-1,0);
        if(!level.addFreshEntity(fireball))return null;
        meteorThunder(level,position);return fireball;
    }

    static void meteorThunder(ServerLevel level,Vec3 position){
        long seed=level.getRandom().nextLong();
        var sound=net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(net.minecraft.sounds.SoundEvents.LIGHTNING_BOLT_THUNDER);
        for(var player:level.players())if(player.position().distanceToSqr(position)<1_000_000)
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(sound,
                    net.minecraft.sounds.SoundSource.WEATHER,position.x,position.y,position.z,10000,1,seed));
    }

    private static final class WaterJob {
        final LevelChunk chunk;final Context context;final boolean water;int section,index;
        WaterJob(LevelChunk chunk,Context context){this.chunk=chunk;this.context=context;water=!Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(WATER_CONVERTED));}
    }
}
