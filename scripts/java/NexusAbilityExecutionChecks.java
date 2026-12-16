package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.*;
import net.minecraft.resources.Identifier;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Actual native effects beyond previous gameplay caps, using the reserved entity fixture patch. */
public final class NexusAbilityExecutionChecks {
    public static void run(ServerLevel level,Vec3 at,List<String> checks){
        var actor=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);
        var owned=new ArrayList<Entity>();actor.setPos(at);actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);actor.setHealth(1);
        try{
            for(int i=1;i<=5;i++){
                var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,6),new TargetSpec(Target.SELF,Filter.LIVING),action(Kind.HEAL,i,40,1,1));
                var stack=Items.AMETHYST_SHARD.getDefaultInstance();stack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(effect),100));
                NexusAbilityRuntime.fire("use_air",actor,null,at,stack);
            }
            require(actor.getHealth()==16,"five programs activate within one tick");
            NexusAbilityEffects.apply(action(Kind.VELOCITY_LOOK,12,40,1,1),actor,actor,at,Items.AIR.getDefaultInstance());
            require(actor.getDeltaMovement().distanceTo(actor.getLookAngle().scale(12))<1e-7&&actor.getDeltaMovement().length()>11.9,"velocity above old cap four: "+actor.getDeltaMovement());
            NexusAbilityEffects.apply(new ActionSpec(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("water_breathing"),new Parameters(300,1200,1,1)),actor,actor,at,Items.AIR.getDefaultInstance());
            require(actor.getEffect(net.minecraft.world.effect.MobEffects.WATER_BREATHING).getAmplifier()==300,"amplifier above255");
            for(int i=0;i<20;i++){var cow=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);cow.setNoAi(true);cow.setNoGravity(true);cow.setPos(at.add(1+i*.1,0,0));cow.setHealth(1);owned.add(cow);require(level.addFreshEntity(cow),"native group fixture");}
            var group=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,80),new TargetSpec(Target.ALL,Filter.MOB),action(Kind.HEAL,3,40,1,1));
            var stack=Items.AMETHYST_SHARD.getDefaultInstance();stack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(group),1));
            NexusAbilityRuntime.fire("use_air",actor,null,at,stack);drain(level);
            require(owned.stream().allMatch(e->((LivingEntity)e).getHealth()==4),"all twenty targets receive effect");
            NexusAbilityEffects.apply(new ActionSpec(Kind.PROJECTILE,Identifier.withDefaultNamespace("arrow"),new Parameters(12,40,1,20)),actor,null,actor.getEyePosition(),stack);
            require(NexusAbilityJobs.pending(level)>0,"large burst is resumable");drain(level);
            var arrows=level.getEntities((Entity)null,AABB.ofSize(actor.getEyePosition(),4,4,4),e->e instanceof net.minecraft.world.entity.projectile.Projectile projectile&&projectile.getOwner()==actor);
            owned.addAll(arrows);require(arrows.size()==20,"all twenty explicit projectiles created beyond ecology cap");
            require(arrows.stream().allMatch(e->Math.abs(e.getDeltaMovement().length()-12)<1e-4),"all projectiles retain speed12");
            owned.forEach(Entity::discard);owned.clear();
            var distant=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);distant.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);distant.setHealth(200);distant.setNoAi(true);distant.setNoGravity(true);distant.setPos(at.add(0,2,20));owned.add(distant);require(level.addFreshEntity(distant),"distant explosion target");
            var fireball=net.minecraft.world.entity.EntityTypes.FIREBALL.create(level,EntitySpawnReason.TRIGGERED);fireball.setPos(at.add(0,1,0));fireball.setOwner(actor);owned.add(fireball);
            var blast=new ActionSpec(Kind.PROJECTILE,Identifier.withDefaultNamespace("fireball"),new Parameters(64,40,80,1));
            NexusArtifactProjectiles.mark(fireball,actor,blast);
            var output=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());fireball.saveWithoutId(output);
            var restored=new ImpactFireball(level);restored.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));restored.setPos(fireball.position());restored.setOwner(actor);owned.add(restored);
            require(NexusArtifactProjectiles.hasPayload(restored),"artifact fireball payload survives native NBT before collision");
            var hitBlock=net.minecraft.core.BlockPos.containing(restored.position()).below();var beforeHit=level.getBlockState(hitBlock);
            try{
                // Projectile.hitTargetOrDeflectSelf intentionally ignores synthetic hits
                // against air. Exercise a real top-face collision, with the target above it.
                level.setBlock(hitBlock,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
                restored.impact(new BlockHitResult(new Vec3(hitBlock.getX()+.5,hitBlock.getY()+1,hitBlock.getZ()+.5),net.minecraft.core.Direction.UP,hitBlock,false));
                require(restored.isRemoved()&&NexusAbilityJobs.pending(level)>0,"saved artifact fireball native impact queues custom blast");drain(level);
                require(distant.getHealth()<200,"radius80 artifact fireball reaches target20 blocks away");
            }finally{level.setBlock(hitBlock,beforeHit,2);}
            var fang=net.minecraft.world.entity.EntityTypes.EVOKER_FANGS.create(level,EntitySpawnReason.TRIGGERED);owned.add(fang);NexusArtifactProjectiles.mark(fang,actor,blast);
            require(NexusArtifactProjectiles.fangDamage(fang,6)==64,"fang power exceeds native six");
            actor.setRemainingFireTicks(100000);actor.setTicksFrozen(100000);
            var longFire=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());actor.saveWithoutId(longFire);
            require(longFire.buildResult().getIntOr("gv2_fire_ticks_int",0)==100000,"long fire int supplement saved");
            var fireCopy=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);owned.add(fireCopy);fireCopy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),longFire.buildResult()));
            require(fireCopy.getRemainingFireTicks()==100000&&fireCopy.getTicksFrozen()==100000,"long fire/frozen ticks survive native entity roundtrip");
            actor.clearFire();actor.saveWithoutId(longFire);require(!longFire.buildResult().contains("gv2_fire_ticks_int"),"cleared fire discards stale long-fire supplement");
            newActions(level,at,actor,owned,checks);
            queryFallbacks(level,at,actor,owned,checks);
            checks.add("artifact duration persistence: fire100000 ticks and frozen100000 ticks survive native NBT; extinguishing removes stale supplementary fire tag");
            checks.add("artifact impact: native saved/reloaded radius80 fireball queues custom wave and damages target20 blocks away; fang payload uses generated damage64");
            checks.add("expanded ability execution: five same-tick programs, velocity12, amplifier300, twenty ALL targets at radius80 and twenty explicit speed12 projectiles; queued work completes without count truncation");
        }finally{owned.forEach(Entity::discard);actor.discard();}
    }
    private static void newActions(ServerLevel level,Vec3 at,LivingEntity actor,List<Entity> owned,List<String> checks){
        var empty=Items.AIR.getDefaultInstance();
        NexusAbilityEffects.apply(action(Kind.SET_HEALTH,75,400,1,1),actor,actor,at,empty);
        require(actor.getHealth()==75,"SET_HEALTH native health");
        NexusAbilityEffects.apply(action(Kind.ABSORPTION,40,400,1,1),actor,actor,at,empty);
        require(actor.getAbsorptionAmount()==40,"ABSORPTION adds native maximum and current shield");
        double base=actor.getAttributeValue(Attributes.MOVEMENT_SPEED);
        NexusAbilityEffects.apply(new ActionSpec(Kind.ATTR_ADD,Identifier.withDefaultNamespace("movement_speed"),new Parameters(.25,400,1,1)),actor,actor,at,empty);
        require(Math.abs(actor.getAttributeValue(Attributes.MOVEMENT_SPEED)-base-.25)<1e-6,"ATTR_ADD native modifier");
        NexusAbilityEffects.apply(new ActionSpec(Kind.ATTR_MULTIPLY_TOTAL,Identifier.withDefaultNamespace("movement_speed"),new Parameters(.5,400,1,1)),actor,actor,at,empty);
        require(Math.abs(actor.getAttributeValue(Attributes.MOVEMENT_SPEED)-(base+.25)*1.5)<1e-6,"ATTR_MULTIPLY_TOTAL native modifier");
        actor.setDeltaMovement(1,2,3);NexusAbilityEffects.apply(action(Kind.INVERT_MOTION,1,400,1,1),actor,actor,at,empty);
        require(actor.getDeltaMovement().equals(new Vec3(-1,-2,-3)),"INVERT_MOTION exact native vector");
        NexusAbilityEffects.apply(action(Kind.STOP_MOTION,1,400,1,1),actor,actor,at,empty);
        require(actor.getDeltaMovement().equals(Vec3.ZERO),"STOP_MOTION native vector");
        var calf=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);owned.add(calf);calf.setPos(at.add(1,0,0));
        NexusAbilityEffects.apply(action(Kind.AGE,1200,400,1,1),actor,calf,calf.position(),empty);
        require(calf.getAge()==-1200&&calf.isBaby(),"AGE native age and baby geometry state");
        calf.setAge(0);NexusAbilityEffects.apply(action(Kind.LOVE,1,400,1,1),actor,calf,calf.position(),empty);
        require(calf.getInLoveTime()==400&&calf.isInLove(),"LOVE native breeding timer");
        var zombie=net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,EntitySpawnReason.TRIGGERED);owned.add(zombie);zombie.setPos(at.add(2,0,0));
        NexusAbilityEffects.apply(action(Kind.ANGER,1,400,1,1),actor,zombie,zombie.position(),empty);
        require(zombie.getTarget()==actor,"ANGER native mob attack target");
        var vehicle=net.minecraft.world.entity.EntityTypes.PIG.create(level,EntitySpawnReason.TRIGGERED);owned.add(vehicle);vehicle.setPos(at.add(3,0,0));
        NexusAbilityEffects.apply(action(Kind.MOUNT,1,400,1,1),actor,vehicle,vehicle.position(),empty);
        require(actor.getVehicle()==vehicle,"MOUNT native riding relationship");
        NexusAbilityEffects.apply(action(Kind.DISMOUNT,1,400,1,1),actor,actor,actor.position(),empty);
        require(actor.getVehicle()==null,"DISMOUNT removes native riding relationship");
        var refreshed=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);owned.add(refreshed);refreshed.setPos(at.add(4,0,0));refreshed.setNoAi(true);refreshed.setNoGravity(true);require(level.addFreshEntity(refreshed),"refreshed modifier native actor added");
        var modifier=Identifier.fromNamespaceAndPath("gv2_probe","refresh_expiry");var nativeAttribute=refreshed.getAttribute(Attributes.MOVEMENT_SPEED);double original=nativeAttribute.getValue();
        nativeAttribute.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(modifier,.25,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
        long now=level.getServer().overworld().getGameTime();NexusAbilityEffects.trackExpiry(level,refreshed,Attributes.MOVEMENT_SPEED,modifier,now+1);
        NexusAbilityEffects.trackExpiry(level,refreshed,Attributes.MOVEMENT_SPEED,modifier,now+100);NexusAbilityEffects.expire(now+2);
        require(nativeAttribute.hasModifier(modifier)&&Math.abs(nativeAttribute.getValue()-original-.25)<1e-6,"older expiration cannot remove refreshed native modifier");
        NexusAbilityEffects.expire(now+101);require(!nativeAttribute.hasModifier(modifier)&&Math.abs(nativeAttribute.getValue()-original)<1e-6,"latest expiration removes refreshed native modifier");
        checks.add("temporary modifier refresh: native movement modifier survives old expiry and is removed only at its replacement expiry");
        checks.add("new native actions: set health75, absorption40, additive and total-multiplier attributes, motion inversion/stop, baby age1200, love400, zombie attack target, mount and dismount; temporary actors owned and cleaned");
    }
    private static void queryFallbacks(ServerLevel level,Vec3 at,LivingEntity actor,List<Entity> owned,List<String> checks){
        var dead=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);owned.add(dead);dead.setPos(actor.position());dead.setHealth(0);
        require(!dead.isAlive()&&!dead.isRemoved(),"dead direct fixture remains present for validity branch");
        var fallback=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);owned.add(fallback);fallback.setPos(actor.position().add(1,0,0));fallback.setNoAi(true);fallback.setNoGravity(true);fallback.setHealth(1);require(level.addFreshEntity(fallback),"long direct fallback target added");
        var directEffect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,80),new TargetSpec(Target.DIRECT,Filter.MOB),action(Kind.HEAL,2,40,1,1));
        var stack=Items.AMETHYST_SHARD.getDefaultInstance();stack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(directEffect),1));
        NexusAbilityRuntime.fire("use_air",actor,dead,at,stack);
        require(NexusAbilityJobs.pending(level)>0,"dead direct at range80 uses resumable fallback query");drain(level);
        require(fallback.getHealth()==3,"dead direct heals nearest valid fallback");
        var isolated=net.minecraft.world.entity.EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);owned.add(isolated);isolated.setPos(at.x,level.getMaxY()-20,at.z);isolated.setHealth(1);
        var positionEffect=new Effect(new PositionSpec(Position.NEAREST,0,0,0,40),new TargetSpec(Target.SELF,Filter.LIVING),action(Kind.HEAL,2,40,1,1));
        var selfStack=Items.AMETHYST_SHARD.getDefaultInstance();selfStack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(positionEffect),1));
        NexusAbilityRuntime.fire("use_air",isolated,null,isolated.position(),selfStack);
        require(NexusAbilityJobs.pending(level)>0,"empty nearest position uses resumable query");drain(level);
        require(isolated.getHealth()==3,"empty asynchronous nearest position falls back to self position");
        checks.add("long query fallback: dead-but-not-removed DIRECT target queues range80 nearest search; empty range40 NEAREST position still executes self effect");
    }
    private static final class ImpactFireball extends net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball {
        ImpactFireball(ServerLevel level){super(net.minecraft.world.entity.EntityTypes.FIREBALL,level);}
        void impact(HitResult hit){hitTargetOrDeflectSelf(hit);}
    }
    private static ActionSpec action(Kind kind,double power,int duration,double radius,int count){return new ActionSpec(kind,Identifier.withDefaultNamespace("stone"),new Parameters(power,duration,radius,count));}
    private static void drain(ServerLevel level){for(int i=0;i<1000&&NexusAbilityJobs.pending(level)>0;i++)NexusAbilityJobs.tick(level);require(NexusAbilityJobs.pending(level)==0,"bounded fixture drains jobs");}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
