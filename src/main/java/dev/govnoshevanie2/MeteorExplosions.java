package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.concurrent.*;

/** Marked meteors only: pure off-thread planning, bounded edits, then a flood-fill pressure wave. */
public final class MeteorExplosions {
    private static final AttachmentType<Boolean> METEOR=AttachmentRegistry.createPersistent(Govnoshevanie2.id("meteor"),Codec.BOOL);
    private static final AttachmentType<Vec3> PENDING_IMPACT=AttachmentRegistry.createPersistent(Govnoshevanie2.id("meteor_impact"),Vec3.CODEC);
    private static final Map<ServerLevel,ArrayDeque<Job>> JOBS=new IdentityHashMap<>();
    private static final int MAX_JOBS=4,CHANGE_BUDGET=768,INSPECT_BUDGET=8192,WAVE_BUDGET=8192,TARGET_BUDGET=2048;
    private static final long TICK_BUDGET_NS=2_000_000;
    private static ThreadPoolExecutor planner;
    private MeteorExplosions() {}
    public static void initialize(){
        MeteorPresentation.initialize();
        ServerTickEvents.END_LEVEL_TICK.register(MeteorExplosions::tick);
        ServerLevelEvents.UNLOAD.register((server,level)->{var jobs=JOBS.remove(level);if(jobs!=null)jobs.forEach(job->job.plan.cancel(false));});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{JOBS.values().forEach(jobs->jobs.forEach(job->job.plan.cancel(false)));JOBS.clear();if(planner!=null){planner.shutdownNow();planner=null;}});
    }
    static void mark(LargeFireball fireball){((AttachmentTarget)fireball).setAttached(METEOR,true);MeteorPresentation.hideNative(fireball);}
    static void addDisplay(ServerLevel level,LargeFireball fireball){MeteorPresentation.add(level,fireball);}
    /** Keep native collision handling but replace accelerating fireball flight with a steady descent. */
    public static void prepareFlight(LargeFireball fireball){
        if(!marked(fireball))return;
        fireball.accelerationPower=0;
        if(!((AttachmentTarget)fireball).hasAttached(PENDING_IMPACT))fireball.setDeltaMovement(0,-1,0);
    }
    public static void markLegacy(LargeFireball fireball){mark(fireball);}
    public static boolean marked(LargeFireball fireball){return Boolean.TRUE.equals(((AttachmentTarget)fireball).getAttached(METEOR));}
    static boolean hasCapacity(ServerLevel level){int count=0;for(var jobs:JOBS.values())count+=jobs.size();return count<MAX_JOBS;}
    /** Returns true even while saturated: a meteor must never fall back to a native power-250 explosion. */
    public static boolean impact(LargeFireball fireball,Vec3 at){
        if(!marked(fireball)||!(fireball.level() instanceof ServerLevel level))return false;
        if(WorldDecay.distance(level,at.x,at.z)<WorldDecayRules.METEOR_MIN_DISTANCE){fireball.discard();return true;}
        if(hasCapacity(level)&&enqueue(level,at,level.getRandom().nextLong())){fireball.discard();return true;}
        ((AttachmentTarget)fireball).setAttached(PENDING_IMPACT,at);fireball.setDeltaMovement(Vec3.ZERO);return true;
    }
    public static boolean retryImpact(LargeFireball fireball){
        Vec3 pending=((AttachmentTarget)fireball).getAttached(PENDING_IMPACT);
        return pending!=null&&impact(fireball,pending);
    }
    static boolean enqueue(ServerLevel level,Vec3 at,long seed){
        if(!hasCapacity(level))return false;
        if(planner==null)planner=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,new ArrayBlockingQueue<>(MAX_JOBS),task->{var thread=new Thread(task,"gv2-meteor-plan");thread.setDaemon(true);thread.setPriority(Thread.MIN_PRIORITY);return thread;});
        planner.allowCoreThreadTimeOut(true);
        CompletableFuture<MeteorCraterPlan> plan;
        try{plan=CompletableFuture.supplyAsync(()->MeteorCraterPlan.create(seed),planner);}
        catch(RejectedExecutionException busy){return false;}
        JOBS.computeIfAbsent(level,ignored->new ArrayDeque<>()).add(new Job(BlockPos.containing(at),plan));
        level.playSound(null,at.x,at.y,at.z,SoundEvents.GENERIC_EXPLODE,SoundSource.BLOCKS,8,.75f);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER,at.x,at.y,at.z,1,0,0,0,0);
        level.gameEvent(GameEvent.EXPLODE,at,GameEvent.Context.of((net.minecraft.world.entity.Entity)null));
        ExplosionAbsorption.capture(level,at,250);
        return true;
    }
    static void tick(ServerLevel level){
        var jobs=JOBS.get(level);if(jobs==null||jobs.isEmpty())return;
        var job=jobs.peek();if(!job.plan.isDone())return;
        if(job.geometry==null){
            try{job.geometry=job.plan.join();}
            catch(CompletionException|CancellationException failure){
                System.err.println("[Govnoshevanie2] Meteor geometry preparation failed: "+failure);
                jobs.remove();if(jobs.isEmpty())JOBS.remove(level);return;
            }
        }
        long deadline=System.nanoTime()+TICK_BUDGET_NS;
        if(!job.excavated)excavate(level,job,deadline);
        else wave(level,job,deadline);
        if(job.complete){jobs.remove();if(jobs.isEmpty())JOBS.remove(level);}
    }
    private static void excavate(ServerLevel level,Job job,long deadline){
        int inspected=0,changed=0;
        while(job.column<job.geometry.bottom.length && inspected<INSPECT_BUDGET && changed<CHANGE_BUDGET){
            if((inspected&31)==0&&System.nanoTime()>=deadline)return;
            int column=job.column,x=job.center.getX()+column%MeteorCraterPlan.DIAMETER-MeteorCraterPlan.RADIUS,z=job.center.getZ()+column/MeteorCraterPlan.DIAMETER-MeteorCraterPlan.RADIUS;
            int bottom=Math.max(level.getMinY(),job.center.getY()+job.geometry.bottom[column]),top=Math.min(level.getMaxY()-1,job.center.getY()+job.geometry.top[column]);
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
            if(bottom>top||chunk==null){job.column++;job.y=Integer.MIN_VALUE;inspected++;continue;}
            if(job.y==Integer.MIN_VALUE)job.y=top;
            var pos=new BlockPos(x,job.y--,z);inspected++;
            if(level.getWorldBorder().isWithinBounds(pos)){
                var state=chunk.getBlockState(pos);
                // Native blast-immune infrastructure remains protected; fluids and obsidian are not immune here.
                if(!state.isAir()&&state.getDestroySpeed(level,pos)>=0){
                    level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE|Block.UPDATE_SUPPRESS_DROPS);
                    changed++;job.changed++;
                }
            }
            if(job.y<bottom){job.column++;job.y=Integer.MIN_VALUE;}
        }
        if(job.column==job.geometry.bottom.length){job.excavated=true;job.wave=new Wave(job.center);}
    }
    private static void wave(ServerLevel level,Job job,long deadline){
        var wave=job.wave;
        if(!wave.started){
            wave.started=true;
            level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(LivingEntity.class),new AABB(job.center).inflate(Wave.RANGE),entity->CrimsonCircle.isCombatTarget(entity)&&entity.isAlive()&&!entity.isSpectator(),wave.targets,2048);
            wave.remainingTargets=wave.targets.size();
            if(wave.remainingTargets==0){job.complete=true;return;}
            // A bedrock impact can leave the exact contact cell solid; seed the air on its top side too.
            for(int y=0;y<=1;y++)wave.offer(level,job.center.getX(),job.center.getY()+y,job.center.getZ());
            wave.layerRemaining=wave.front.size();
        }
        int visited=0,checked=0;
        if(wave.layerRemaining==0)wave.checkingTargets=true;
        while(!wave.front.isEmpty()&&visited<WAVE_BUDGET){
            if((visited&31)==0&&System.nanoTime()>=deadline)return;
            if(wave.checkingTargets){
                while(wave.targetCursor<wave.targets.size()){
                    if(checked++>=TARGET_BUDGET||System.nanoTime()>=deadline)return;
                    damage(level,job,wave.targetCursor++);
                    if(job.complete)return;
                }
                wave.checkingTargets=false;wave.targetCursor=0;wave.depth++;wave.layerRemaining=wave.front.size();
            }
            int cell=wave.front.dequeueInt();visited++;
            int x=cell%Wave.SIZE,z=(cell/Wave.SIZE)%Wave.SIZE,y=cell/(Wave.SIZE*Wave.SIZE);
            wave.reached.set(cell);
            int wx=x+wave.minX,wy=y+wave.minY,wz=z+wave.minZ;
            if(wave.depth<Wave.RANGE){
                wave.offer(level,wx-1,wy,wz);wave.offer(level,wx+1,wy,wz);wave.offer(level,wx,wy-1,wz);wave.offer(level,wx,wy+1,wz);wave.offer(level,wx,wy,wz-1);wave.offer(level,wx,wy,wz+1);
            }
            if(--wave.layerRemaining==0){
                wave.checkingTargets=true;
            }
        }
        if(wave.front.isEmpty()){
            while(wave.targetCursor<wave.targets.size()){
                if(checked++>=TARGET_BUDGET||System.nanoTime()>=deadline)return;
                damage(level,job,wave.targetCursor++);
                if(job.complete)return;
            }
            job.complete=true;
        }
    }
    private static void damage(ServerLevel level,Job job,int index){
            var wave=job.wave;var entity=wave.targets.get(index);
            if(entity==null)return;
            if(!entity.isAlive()||entity.isRemoved()||entity.level()!=level){wave.targets.set(index,null);if(--wave.remainingTargets==0)job.complete=true;return;}
            Vec3 middle=entity.getBoundingBox().getCenter();
            if(!wave.reached(entity.getX(),entity.getY()+.1,entity.getZ())&&!wave.reached(middle.x,middle.y,middle.z)&&!wave.reached(entity.getX(),entity.getEyeY(),entity.getZ()))return;
            wave.targets.set(index,null);double distance=middle.distanceTo(Vec3.atCenterOf(job.center)),strength=Math.max(0,1-distance/Wave.RANGE);
            if(--wave.remainingTargets==0)job.complete=true;
            if(strength<=0)return;
            entity.hurtServer(level,level.damageSources().explosion(null,null),(float)(80*strength*strength+1));
            entity.push(middle.subtract(Vec3.atCenterOf(job.center)).normalize().scale(strength*2));
            entity.syncVelocity=true;
            if(entity instanceof net.minecraft.server.level.ServerPlayer player)
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
    }
    static boolean pending(ServerLevel level){return JOBS.containsKey(level);}
    public static boolean fluidPending(ServerLevel level,BlockPos pos){
        var jobs=JOBS.get(level);if(jobs==null)return false;
        for(var job:jobs){
            if(job.excavated||job.geometry==null)continue;
            int x=pos.getX()-job.center.getX()+MeteorCraterPlan.RADIUS,z=pos.getZ()-job.center.getZ()+MeteorCraterPlan.RADIUS;
            if(x<0||x>=MeteorCraterPlan.DIAMETER||z<0||z>=MeteorCraterPlan.DIAMETER)continue;
            int i=z*MeteorCraterPlan.DIAMETER+x,y=pos.getY()-job.center.getY();
            if(y>=job.geometry.bottom[i]&&y<=job.geometry.top[i])return true;
        }
        return false;
    }
    private static final class Job {
        final BlockPos center;final CompletableFuture<MeteorCraterPlan> plan;
        MeteorCraterPlan geometry;int column,y=Integer.MIN_VALUE,changed;boolean excavated,complete;Wave wave;
        Job(BlockPos center,CompletableFuture<MeteorCraterPlan> plan){this.center=center;this.plan=plan;}
    }
    private static final class Wave {
        static final int RANGE=80,SIZE=RANGE*2+1;
        final int minX,minY,minZ;final BlockPos center;
        final BitSet seen=new BitSet(),reached=new BitSet();final IntArrayFIFOQueue front=new IntArrayFIFOQueue();final List<LivingEntity> targets=new ArrayList<>();
        boolean started,checkingTargets;int depth,layerRemaining,targetCursor,remainingTargets;
        Wave(BlockPos center){this.center=center;minX=center.getX()-RANGE;minY=center.getY()-RANGE;minZ=center.getZ()-RANGE;}
        int index(int x,int y,int z){return ((y-minY)*SIZE+z-minZ)*SIZE+x-minX;}
        boolean reached(double x,double y,double z){int bx=(int)Math.floor(x),by=(int)Math.floor(y),bz=(int)Math.floor(z);return contains(bx,by,bz)&&reached.get(index(bx,by,bz));}
        boolean contains(int x,int y,int z){return x>=minX&&x<minX+SIZE&&y>=minY&&y<minY+SIZE&&z>=minZ&&z<minZ+SIZE;}
        void offer(ServerLevel level,int x,int y,int z){
            if(!contains(x,y,z)||y<level.getMinY()||y>=level.getMaxY())return;
            int cell=index(x,y,z);if(seen.get(cell))return;seen.set(cell);
            if(center.distToCenterSqr(x+.5,y+.5,z+.5)>RANGE*RANGE)return;
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);if(chunk==null)return;
            var pos=new BlockPos(x,y,z);var state=chunk.getBlockState(pos);
            if(!state.getCollisionShape(level,pos).isEmpty())return;
            front.enqueue(cell);
        }
    }
}
