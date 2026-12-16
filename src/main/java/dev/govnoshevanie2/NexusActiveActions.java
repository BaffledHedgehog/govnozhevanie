package dev.govnoshevanie2;

import java.util.*;
import java.util.function.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.*;
import static dev.govnoshevanie2.NexusActiveActionCatalog.*;
import static dev.govnoshevanie2.NexusAbility.*;

/**200 named compound actions; delayed work and loaded-entity queries have bounded per-tick cost. */
final class NexusActiveActions {
    private static final Map<ServerLevel,NavigableMap<Long,ArrayDeque<Runnable>>> SCHEDULED=new IdentityHashMap<>();
    private NexusActiveActions() {}
    static void initialize(){
        ServerTickEvents.END_LEVEL_TICK.register(NexusActiveActions::tick);
        ServerLevelEvents.UNLOAD.register((server,level)->SCHEDULED.remove(level));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->SCHEDULED.keySet().removeIf(level->level.getServer()==server));
    }
    static boolean isActiveTrigger(String event){
        return event.startsWith("use_")||event.startsWith("attack_entity")||event.startsWith("hit_entity")
                ||event.startsWith("mine_start")||event.startsWith("block_break")||event.startsWith("projectile_")
                ||Set.of("critical_hit","enchantment_hit","release_use","charge","bow_charge","crossbow_charge","crossbow_load","trident_charge","consume","eat","drink","ignite","shear","brush","horn").contains(event);
    }
    static void schedule(ServerLevel level,long delay,Runnable action){
        long due=level.getGameTime()+Math.max(1,delay);
        SCHEDULED.computeIfAbsent(level,ignored->new TreeMap<>()).computeIfAbsent(due,ignored->new ArrayDeque<>()).addLast(action);
    }
    static void tick(ServerLevel level){
        tick(level,level.getGameTime());
    }
    static void tick(ServerLevel level,long now){
        var jobs=SCHEDULED.get(level);if(jobs==null)return;
        int work=0;
        while(!jobs.isEmpty()&&jobs.firstKey()<=now&&work++<128){
            var first=jobs.firstEntry();var action=first.getValue().removeFirst();if(first.getValue().isEmpty())jobs.pollFirstEntry();
            NexusAbilityRuntime.guarded(action);
        }
        if(jobs.isEmpty())SCHEDULED.remove(level);
    }
    static int pending(ServerLevel level){var jobs=SCHEDULED.get(level);if(jobs==null)return 0;int count=0;for(var queue:jobs.values())count+=queue.size();return count;}

    static void cast(ActionSpec action,LivingEntity actor,Vec3 at,ItemStack item){
        var definition=find(action.registryId());if(definition==null||!(actor.level() instanceof ServerLevel level)||!live(actor,level))return;
        Vec3 origin=NexusAbilityRuntime.bounded(at,level),eye=actor.getEyePosition(),direction=actor.getLookAngle();
        if(!new LoadedCollisionView(level).getBlockState(BlockPos.containing(origin)).getCollisionShape(new LoadedCollisionView(level),BlockPos.containing(origin)).isEmpty())origin=origin.subtract(direction.scale(.75));
        double range=Math.max(action.parameters().radius(),eye.distanceTo(origin));
        var cast=new Cast(definition,action,actor,item,origin,eye,direction,range);
        level.gameEvent(actor,GameEvent.ITEM_INTERACT_START,BlockPos.containing(actor.position()));
        if(definition.delivery()==Delivery.CHAIN)cast.chain(origin,action.parameters().count(),new HashSet<>());
        else if(definition.delivery()==Delivery.RUNE){
            long expiry=level.getGameTime()+action.parameters().duration();
            schedule(level,Math.max(1,action.parameters().duration()/10),()->cast.watch(expiry));
        }else cast.pulse(action.parameters().count());
    }
    private static boolean live(LivingEntity actor,ServerLevel level){return actor.isAlive()&&!actor.isRemoved()&&actor.level()==level&&level.hasChunkAt(actor.blockPosition());}
    private static boolean eligible(Definition definition,LivingEntity actor,Entity entity){
        if(!(entity instanceof LivingEntity living)||!living.isAlive()||living.isRemoved()||living.level()!=actor.level())return false;
        if(definition.payload()==Payload.FURY&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)==null&&living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED)==null)return false;
        if(definition.beneficial())return living==actor||actor.isAlliedTo(living)||(actor instanceof Enemy?living instanceof Enemy:!(living instanceof Enemy));
        return living!=actor&&!actor.isAlliedTo(living);
    }

    private static final class Cast {
        final Definition definition;final ActionSpec action;final LivingEntity actor;final ItemStack item;
        final ServerLevel level;final Vec3 origin,eye,direction;final double range;
        Cast(Definition d,ActionSpec a,LivingEntity actor,ItemStack item,Vec3 origin,Vec3 eye,Vec3 direction,double range){this.definition=d;this.action=a;this.actor=actor;this.item=item;this.level=(ServerLevel)actor.level();this.origin=origin;this.eye=eye;this.direction=direction;this.range=range;}
        void payload(LivingEntity target,Vec3 center,Runnable done){
            payload(target,center,done,done);
        }
        void payload(LivingEntity target,Vec3 center,Runnable success,Runnable blocked){
            if(!live(actor,level)||!eligible(definition,actor,target)){blocked.run();return;}
            Vec3 captured=target.getBoundingBox().getCenter(),destination=captured;
            if(definition.delivery()==Delivery.BOLT){
                var hit=target.getBoundingBox().inflate(beamWidth(action.parameters().radius())).clip(eye,eye.add(direction.scale(range)));
                if(hit.isEmpty()){blocked.run();return;}destination=hit.get();
            }
            visible(level,actor,definition.delivery()==Delivery.BOLT||definition.delivery()==Delivery.CONE?eye:center,destination,()->{
                if(!live(actor,level)||!eligible(definition,actor,target)||target.getBoundingBox().getCenter().distanceToSqr(captured)>.0625){blocked.run();return;}
                NexusActivePayloads.apply(definition,action,actor,target,center,item);success.run();
            },blocked);
        }
        void visual(Vec3 at){if(level.hasChunkAt(BlockPos.containing(at)))level.sendParticles(definition.beneficial()?ParticleTypes.HAPPY_VILLAGER:ParticleTypes.ENCHANT,at.x,at.y,at.z,2,.15,.15,.15,0);}
        void pulse(int remaining){
            if(remaining<=0||!live(actor,level))return;
            var delivery=definition.delivery();Vec3 center=delivery==Delivery.BOLT||delivery==Delivery.CONE?eye:origin;
            visual(center);
            Runnable repeat=()->{if(remaining>1&&live(actor,level))schedule(level,10,()->pulse(remaining-1));};
            if(delivery==Delivery.BOLT){
                select(center,entity->{var hit=entity.getBoundingBox().inflate(beamWidth(action.parameters().radius())).clip(eye,eye.add(direction.scale(range)));return hit.isPresent()?hit.get().distanceTo(eye):Double.POSITIVE_INFINITY;},target->payload(target,center,repeat),()->{
                    if(definition.beneficial())payload(actor,center,repeat);else repeat.run();
                });
            }else{
                NexusAbilityJobs.scan(level,entity->eligible(definition,actor,entity)&&inShape(delivery,center,direction,entity.getBoundingBox().getCenter(),range,action.parameters().radius()),entity->payload((LivingEntity)entity,center,()->{}),repeat);
            }
        }
        void select(Vec3 center,ToDoubleFunction<LivingEntity> order,Consumer<LivingEntity> found,Runnable empty){
            LivingEntity[] chosen={null};double[] best={Double.POSITIVE_INFINITY};
            NexusAbilityJobs.scan(level,entity->eligible(definition,actor,entity)&&entity!=actor,entity->{
                var living=(LivingEntity)entity;double distance=order.applyAsDouble(living);
                if(distance<best[0]){best[0]=distance;chosen[0]=living;}
            },()->{if(!live(actor,level))return;if(chosen[0]!=null&&eligible(definition,actor,chosen[0]))found.accept(chosen[0]);else empty.run();});
        }
        void chain(Vec3 center,int remaining,Set<UUID> visited){
            if(remaining<=0||!live(actor,level))return;
            select(center,target->{double distance=target.position().distanceTo(center);return visited.contains(target.getUUID())||distance>action.parameters().radius()?Double.POSITIVE_INFINITY:distance;},target->{
                visited.add(target.getUUID());Vec3 next=target.position();
                payload(target,center,()->{if(remaining>1)schedule(level,10,()->chain(next,remaining-1,visited));},()->{});
            },()->{if(visited.isEmpty()&&definition.beneficial())payload(actor,center,()->{});});
        }
        void watch(long expiry){
            if(!live(actor,level)||level.getGameTime()>expiry||!level.hasChunkAt(BlockPos.containing(origin)))return;
            visual(origin);
            // Rune arms at a fixed point and fires only when a valid recipient enters.
            LivingEntity[] intruder={null};
            NexusAbilityJobs.scan(level,entity->eligible(definition,actor,entity)&&entity.getBoundingBox().getCenter().distanceTo(origin)<=action.parameters().radius(),entity->{if(intruder[0]==null)intruder[0]=(LivingEntity)entity;},()->{
                if(!live(actor,level)||level.getGameTime()>expiry)return;
                if(intruder[0]==null)schedule(level,10,()->watch(expiry));else pulse(action.parameters().count());
            });
        }
    }
    private static double beamWidth(double radius){return .15+.1*Math.log1p(radius);}
    static boolean inShape(Delivery delivery,Vec3 origin,Vec3 direction,Vec3 point,double range,double radius){
        Vec3 offset=point.subtract(origin);double distance=offset.length();
        if(delivery==Delivery.NOVA||delivery==Delivery.RUNE||delivery==Delivery.CHAIN)return distance<=radius;
        Vec3 unit=direction.normalize();double forward=offset.dot(unit);
        if(forward<0||forward>range)return false;
        double perpendicular=offset.subtract(unit.scale(forward)).length();
        return perpendicular<=(delivery==Delivery.BOLT?beamWidth(radius):.25+forward*radius/Math.max(.001,range));
    }
    private static void visible(ServerLevel level,LivingEntity actor,Vec3 from,Vec3 to,Runnable success,Runnable blocked){
        Vec3 delta=to.subtract(from);double distance=delta.length();
        if(!Double.isFinite(distance)){blocked.run();return;}
        var view=new LoadedCollisionView(level);
        NexusAbilityJobs.submit(level,new BooleanSupplier(){double cursor;public boolean getAsBoolean(){
            if(!live(actor,level)){blocked.run();return true;}
            double next=Math.min(distance,cursor+.5);Vec3 start=distance==0?from:from.add(delta.scale(cursor/distance)),end=distance==0?to:from.add(delta.scale(next/distance));
            if(!level.hasChunkAt(BlockPos.containing(start))||!level.hasChunkAt(BlockPos.containing(end))||view.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor)).getType()!=HitResult.Type.MISS){blocked.run();return true;}
            cursor=next;if(cursor>=distance){success.run();return true;}return false;
        }});
    }
    static double utility(ActionSpec action){
        var definition=find(action.registryId());if(definition==null)return 0;
        var p=action.parameters();double targets=1+3*(1-Math.exp(-p.radius()/8));
        double factor=switch(definition.delivery()){
            case BOLT->p.count();case NOVA->targets*p.count();case CONE->(1+(targets-1)*.5)*p.count();
            case CHAIN->Math.min(p.count(),targets);case RUNE->targets*p.count()*.65;
        };
        double value=NexusActivePayloads.utility(definition.payload(),p)*factor;
        return Double.isNaN(value)?0:Math.clamp(value,0,Double.MAX_VALUE);
    }
}
