package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Work quotas pace completion; they never reduce the requested count or target radius. */
public final class NexusAbilityJobs {
    private static final class State {final NavigableMap<Integer,UUID> entities=new TreeMap<>();final ArrayDeque<BooleanSupplier> jobs=new ArrayDeque<>();}
    private static final Map<ServerLevel,State> STATES=new IdentityHashMap<>();
    private static State state(ServerLevel level){return STATES.computeIfAbsent(level,k->new State());}
    private NexusAbilityJobs(){}
    public static void initialize(){
        ServerEntityEvents.ENTITY_LOAD.register((entity,level)->state(level).entities.put(entity.getId(),entity.getUUID()));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity,level)->{var existing=STATES.get(level);if(existing!=null)existing.entities.remove(entity.getId());});
        ServerLevelEvents.UNLOAD.register((server,level)->STATES.remove(level));
        ServerTickEvents.END_LEVEL_TICK.register(NexusAbilityJobs::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server->STATES.keySet().removeIf(level->level.getServer()==server));
    }
    public static void submit(ServerLevel level,BooleanSupplier step){state(level).jobs.addLast(step);}
    static void tick(ServerLevel level){var s=state(level);int work=0;while(!s.jobs.isEmpty()&&work++<256){var job=s.jobs.removeFirst();boolean[] complete={false};NexusAbilityRuntime.guarded(()->complete[0]=job.getAsBoolean());if(!complete[0])s.jobs.addLast(job);}}
    public static int pending(ServerLevel level){return state(level).jobs.size();}
    static void targets(LivingEntity actor,TargetSpec spec,Entity direct,Vec3 at,double range,Consumer<Entity> action){targets(actor,spec,direct,at,range,action,()->{});}
    static void targets(LivingEntity actor,TargetSpec spec,Entity direct,Vec3 at,double range,Consumer<Entity> action,Runnable empty){
        var level=(ServerLevel)actor.level();var s=state(level);int last=s.entities.isEmpty()?0:s.entities.lastKey();
        submit(level,new BooleanSupplier(){int cursor=Integer.MIN_VALUE,seen;Entity chosen;double best=spec.mode()==Target.FARTHEST?-1:Double.POSITIVE_INFINITY;
            public boolean getAsBoolean(){var next=s.entities.higherEntry(cursor);
                if(next==null||next.getKey()>last){if(chosen!=null&&!chosen.isRemoved())action.accept(chosen);else empty.run();return true;}
                cursor=next.getKey();var e=level.getEntity(next.getValue());if(e==null||e==actor||!e.isAlive()||!NexusAbilityRuntime.matches(spec.filter(),e))return false;
                double d=e.position().distanceTo(at);if(d>range)return false;
                if(spec.mode()==Target.ALL){action.accept(e);return false;}
                if(spec.mode()==Target.RANDOM){if(actor.getRandom().nextInt(++seen)==0)chosen=e;}
                else if(spec.mode()==Target.FARTHEST?d>best:d<best){best=d;chosen=e;}
                return false;
            }});
    }
    private static void scan(ServerLevel level,Predicate<Entity> filter,Consumer<Entity> action){scan(level,filter,action,()->{});}
    static void scan(ServerLevel level,Predicate<Entity> filter,Consumer<Entity> action,Runnable completed){
        var s=state(level);int last=s.entities.isEmpty()?0:s.entities.lastKey();
        submit(level,new BooleanSupplier(){int cursor=Integer.MIN_VALUE;public boolean getAsBoolean(){var next=s.entities.higherEntry(cursor);if(next==null||next.getKey()>last){completed.run();return true;}cursor=next.getKey();var entity=level.getEntity(next.getValue());if(entity!=null&&!entity.isRemoved()&&filter.test(entity))action.accept(entity);return false;}});
    }
    static void aim(LivingEntity actor,double range,Consumer<Vec3> completed){
        var level=(ServerLevel)actor.level();Vec3 start=actor.getEyePosition(),direction=actor.getLookAngle();
        submit(level,new BooleanSupplier(){double distance=.5;Vec3 last=start;public boolean getAsBoolean(){if(distance>range){completed.accept(last);return true;}Vec3 raw=start.add(direction.scale(distance));Vec3 at=NexusAbilityRuntime.bounded(raw,level);if(!raw.equals(at)){completed.accept(last);return true;}distance+=.5;var pos=net.minecraft.core.BlockPos.containing(at);if(!level.hasChunkAt(pos)){completed.accept(last);return true;}var view=new LoadedCollisionView(level);if(!view.getBlockState(pos).getCollisionShape(view,pos).isEmpty()){completed.accept(at);return true;}if(at.equals(last)){completed.accept(last);return true;}last=at;return false;}});
    }
    static void explosion(LivingEntity actor,Vec3 origin,double radius,double strength){
        explosion((ServerLevel)actor.level(),actor,actor,origin,radius,strength);
    }
    public static void explosion(ServerLevel level,Entity source,LivingEntity owner,Vec3 origin,double radius,double strength){
        if(!(radius>0))return;
        level.playSound(null,net.minecraft.core.BlockPos.containing(origin),net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(),net.minecraft.sounds.SoundSource.BLOCKS,4,1);
        scan(level,entity->entity instanceof LivingEntity&&entity!=source&&entity.position().distanceTo(origin)<=radius,target->{
            Vec3 delta=target.getBoundingBox().getCenter().subtract(origin);double distance=delta.length();int steps=(int)Math.min(Integer.MAX_VALUE,Math.ceil(distance*2));
            submit(level,new BooleanSupplier(){int cursor=1;public boolean getAsBoolean(){if(target.isRemoved())return true;
                if(cursor<steps){var pos=net.minecraft.core.BlockPos.containing(origin.add(delta.scale(cursor++/(double)steps)));if(!level.hasChunkAt(pos))return true;var view=new LoadedCollisionView(level);if(!view.getBlockState(pos).getCollisionShape(view,pos).isEmpty())return true;return false;}
                double exposure=Math.max(0,1-distance/radius);float damage=(float)Math.min(Float.MAX_VALUE,Math.max(1,(exposure*exposure+exposure)*strength));
                if(target instanceof LivingEntity living)living.hurtServer(level,level.damageSources().explosion(source,owner),damage);
                Vec3 velocity=delta.normalize().scale(exposure*strength);target.push(velocity.x,velocity.y,velocity.z);target.syncVelocity=true;return true;
            }});
        });
    }
}
