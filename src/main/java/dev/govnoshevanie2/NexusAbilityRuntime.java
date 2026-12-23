package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.*;
import net.minecraft.core.BlockPos;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Dispatch with per-program cooldowns and cooperative large requests; native interactions retain ownership. */
public final class NexusAbilityRuntime {
    private static final ThreadLocal<Boolean> ACTIVE=ThreadLocal.withInitial(()->false);
    private static final ThreadLocal<Set<LivingEntity>> EFFECT_GUARD=ThreadLocal.withInitial(()->Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final Map<LivingEntity,Budget> BUDGETS=new WeakHashMap<>();
    private static final class Budget {

        final Map<NexusAbility,Long> cooldowns=new HashMap<>();
    }
    private NexusAbilityRuntime() {}
    public static void initialize(){NexusAbilityFeedback.initialize();ServerLifecycleEvents.SERVER_STOPPED.register(s->BUDGETS.clear());NexusAbilityEffects.initialize();NexusAbilityJobs.initialize();NexusArtifactProjectiles.initialize();NexusActiveActions.initialize();NexusStructureAbilities.initialize();}
    public static boolean hasAbilities(LivingEntity actor){
        if(!NexusMobAbilities.abilities(actor).isEmpty())return true;
        for(var slot:EquipmentSlot.values())if(actor.getItemBySlot(slot).has(Content.NEXUS_ABILITY))return true;
        if(actor instanceof ServerPlayer player)for(int i=0;i<player.getInventory().getContainerSize();i++)if(player.getInventory().getItem(i).has(Content.NEXUS_ABILITY))return true;
        return false;
    }
    public static void fire(String event,LivingEntity actor,Entity target,Vec3 point,ItemStack active){fire(event,actor,target,point,active,0);}
    public static void fire(String event,LivingEntity actor,Entity target,Vec3 point,ItemStack active,double amount){
        if(!NexusAbilityTriggers.allNames().contains(event))return;
        if(ACTIVE.get()||actor.isRemoved()||!(actor.level() instanceof ServerLevel level))return;
        if(active!=null&&!active.has(Content.NEXUS_ABILITY)&&NexusMobAbilities.abilities(actor).isEmpty())return;
        if(active==null&&!hasAbilities(actor))return;
        var budget=BUDGETS.computeIfAbsent(actor,k->new Budget());long now=level.getGameTime();budget.cooldowns.values().removeIf(until->until<=now);
        ACTIVE.set(true);try{
            if(active!=null)dispatch(event,actor,target,point,active,active.get(Content.NEXUS_ABILITY),amount,budget,now);
            else {
                var seen=Collections.newSetFromMap(new IdentityHashMap<ItemStack,Boolean>());
                var slots=EquipmentSlot.values();
                for(int s=0;s<slots.length;s++){
                    var slot=slots[(s+(int)Math.floorMod(now/20,slots.length))%slots.length];
                    if(event.equals("tick_held")&&slot!=EquipmentSlot.MAINHAND&&slot!=EquipmentSlot.OFFHAND)continue;
                    var stack=actor.getItemBySlot(slot);if(seen.add(stack))dispatch(event,actor,target,point,stack,stack.get(Content.NEXUS_ABILITY),amount,budget,now);
                }
                if(event.equals("tick_inventory")&&actor instanceof ServerPlayer player)for(int i=0;i<player.getInventory().getContainerSize();i++){
                    int size=player.getInventory().getContainerSize();var stack=player.getInventory().getItem((i+(int)Math.floorMod(now/20,size))%size);if(seen.add(stack))dispatch(event,actor,target,point,stack,stack.get(Content.NEXUS_ABILITY),amount,budget,now);
                }
            }
            var innate=NexusMobAbilities.abilities(actor);for(int i=0;i<innate.size();i++)dispatch(event,actor,target,point,ItemStack.EMPTY,innate.get((i+(int)Math.floorMod(now/20,innate.size()))%innate.size()),amount,budget,now);
        }finally{ACTIVE.remove();}
    }
    private static void dispatch(String event,LivingEntity actor,Entity direct,Vec3 point,ItemStack stack,NexusAbility ability,double amount,Budget budget,long now){
        activate(event,actor,direct,point,stack,ability,amount,budget,now,false);
    }
    private static boolean activate(String event,LivingEntity actor,Entity direct,Vec3 point,ItemStack stack,NexusAbility ability,double amount,Budget budget,long now,boolean incoming){
        var upgraded=NexusRelicPolicy.ownerProtection(stack,ability);
        if(upgraded!=ability){ability=upgraded;if(!stack.isEmpty())stack.set(Content.NEXUS_ABILITY,upgraded);}
        if(ability==null||!ability.trigger().equals(event)||budget.cooldowns.getOrDefault(ability,0L)>now)return false;
        if(!stack.isEmpty()&&!NexusAbilityTriggers.compatible(event,stack))return false;
        // An empty cleansing timer must not consume the next real protection proc.
        if(!incoming&&event.startsWith("tick")&&idleSelfCures(ability,actor))return false;
        var c=ability.conditions();double health=actor.getHealth()/Math.max(.001,actor.getMaxHealth());
        if(health<c.minHealth()||health>c.maxHealth()||amount<c.minAmount())return false;
        boolean flag=switch(c.flag()){case ANY->true;case SNEAKING->actor.isShiftKeyDown();case WET->actor.isInWater();case BURNING->actor.isOnFire();case AIRBORNE->!actor.onGround();};
        if(!flag||actor.getRandom().nextDouble()>=c.chance())return false;
        int duration=actor instanceof ServerPlayer player?ArtifactAbilityPassives.spend(player,ability,ability.cooldownTicks()):ability.cooldownTicks();
        budget.cooldowns.put(ability,now+duration);
        var feedback=NexusAbilityFeedback.cast((ServerLevel)actor.level(),actor,NexusAbilityFeedback.signature(ability));
        var iterator=ability.effects().iterator();
        if(ability.effects().size()<=8)while(iterator.hasNext())execute(iterator.next(),actor,direct,point,stack,feedback);
        else NexusAbilityJobs.submit((ServerLevel)actor.level(),()->{if(!iterator.hasNext())return true;execute(iterator.next(),actor,direct,point,stack,feedback);return !iterator.hasNext();});
        return true;
    }
    private static boolean selfCure(Effect effect){return effect.target().mode()==Target.SELF
            &&(effect.action().kind()==Kind.CLEAR_EFFECT||effect.action().kind()==Kind.CLEAR_ALL_EFFECTS);}
    private static boolean idleSelfCures(NexusAbility ability,LivingEntity actor){
        if(ability.effects().isEmpty())return false;
        for(var effect:ability.effects()){
            if(!selfCure(effect))return false;
            if(effect.action().kind()==Kind.CLEAR_ALL_EFFECTS){if(!actor.getActiveEffects().isEmpty())return false;}
            else if(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.get(effect.action().registryId()).map(actor::hasEffect).orElse(false))return false;
        }
        return true;
    }
    /** Passive self-cleanses run on effect insertion/update, including instantaneous effects.
     * The original trigger state, roll and shared cooldown still govern the proc. */
    public static boolean cancelIncomingEffect(LivingEntity actor,net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> incoming){
        if(actor.isRemoved()||!(actor.level() instanceof ServerLevel level)||!hasPassiveCure(actor))return false;
        var guard=EFFECT_GUARD.get();if(!guard.add(actor))return false;
        boolean previous=ACTIVE.get();ACTIVE.set(true);
        try{
            long now=level.getGameTime();
            var seen=Collections.newSetFromMap(new IdentityHashMap<ItemStack,Boolean>());
            for(var slot:EquipmentSlot.values()){
                var stack=actor.getItemBySlot(slot);var ability=stack.get(Content.NEXUS_ABILITY);
                if(ability!=null&&ability.trigger().equals("tick_held")&&slot!=EquipmentSlot.MAINHAND&&slot!=EquipmentSlot.OFFHAND)continue;
                if(seen.add(stack)&&incomingProgram(actor,stack,ability,incoming,now))return true;
            }
            if(actor instanceof ServerPlayer player)for(int i=0;i<player.getInventory().getContainerSize();i++){
                var stack=player.getInventory().getItem(i);var ability=stack.get(Content.NEXUS_ABILITY);
                if(ability!=null&&ability.trigger().equals("tick_inventory")&&seen.add(stack)&&incomingProgram(actor,stack,ability,incoming,now))return true;
            }
            for(var ability:NexusMobAbilities.abilities(actor))if(incomingProgram(actor,ItemStack.EMPTY,ability,incoming,now))return true;
            return false;
        }finally{if(previous)ACTIVE.set(true);else ACTIVE.remove();guard.remove(actor);if(guard.isEmpty())EFFECT_GUARD.remove();}
    }
    private static boolean passiveCure(NexusAbility ability){
        if(ability==null||!ability.trigger().startsWith("tick"))return false;
        for(var effect:ability.effects())if(selfCure(effect))return true;
        return false;
    }
    private static boolean hasPassiveCure(LivingEntity actor){
        for(var slot:EquipmentSlot.values())if(passiveCure(actor.getItemBySlot(slot).get(Content.NEXUS_ABILITY)))return true;
        if(actor instanceof ServerPlayer player)for(int i=0;i<player.getInventory().getContainerSize();i++){
            var ability=player.getInventory().getItem(i).get(Content.NEXUS_ABILITY);
            if(ability!=null&&ability.trigger().equals("tick_inventory")&&passiveCure(ability))return true;
        }
        for(var ability:NexusMobAbilities.abilities(actor))if(passiveCure(ability))return true;
        return false;
    }
    private static boolean incomingProgram(LivingEntity actor,ItemStack stack,NexusAbility ability,net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> incoming,long now){
        if(ability==null||!NexusAbilityTriggers.periodicActive(actor,ability.trigger()))return false;
        var id=net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getKey(incoming.value());
        for(var effect:ability.effects())if(selfCure(effect)&&(effect.action().kind()==Kind.CLEAR_ALL_EFFECTS||effect.action().registryId().equals(id))){
            var budget=BUDGETS.computeIfAbsent(actor,ignored->new Budget());budget.cooldowns.values().removeIf(until->until<=now);
            return activate(ability.trigger(),actor,null,actor.position(),stack,ability,0,budget,now,true);
        }
        return false;
    }
    static void guarded(Runnable action){boolean old=ACTIVE.get();ACTIVE.set(true);try{action.run();}finally{if(old)ACTIVE.set(true);else ACTIVE.remove();}}
    private static void execute(Effect effect,LivingEntity actor,Entity direct,Vec3 point,ItemStack stack,java.util.function.Consumer<Vec3> feedback){
        double scale=1+ArtifactPassives.value(actor,"ability_radius");
        if(scale>1) {
            var p=effect.position();
            effect=new Effect(new PositionSpec(p.mode(),p.x(),p.y(),p.z(),ArtifactPassives.finite(p.range()*scale)),effect.target(),effect.action());
        }
        executeScaled(effect,actor,direct,point,stack,feedback);
    }
    public static void refund(LivingEntity actor,long ticks) {
        var budget=BUDGETS.get(actor);if(budget==null||ticks<=0)return;
        long now=actor.level().getGameTime();
        budget.cooldowns.replaceAll((key,until)->Math.max(now,until-ticks));
    }
    private static void executeScaled(Effect effect,LivingEntity actor,Entity direct,Vec3 point,ItemStack stack,java.util.function.Consumer<Vec3> feedback){
        if(NexusStructureAbilities.structure(effect.action().kind())){NexusStructureAbilities.cast(effect.action(),actor,stack);feedback.accept(actor.position());return;}
        // A self-cleanse has no remote spatial target. Saved positional modifiers
        // must not prevent removing an old effect when that remote chunk is absent.
        if(selfCure(effect)){NexusAbilityEffects.apply(effect.action(),actor,actor,actor.position(),stack);feedback.accept(actor.position());return;}
        if(effect.position().mode()==Position.AIM&&effect.position().range()>32){NexusAbilityJobs.aim(actor,effect.position().range(),at->deliver(effect,actor,direct,offset(effect.position(),actor,at),stack,feedback));return;}
        if(effect.position().mode()==Position.NEAREST&&effect.position().range()>32){NexusAbilityJobs.targets(actor,new TargetSpec(Target.NEAREST,Filter.LIVING),direct,actor.position(),effect.position().range(),entity->deliver(effect,actor,direct,offset(effect.position(),actor,entity.position()),stack,feedback),()->deliver(effect,actor,direct,offset(effect.position(),actor,actor.position()),stack,feedback));return;}
        Vec3 at=position(effect.position(),actor,direct,point);
        deliver(effect,actor,direct,at,stack,feedback);
    }
    private static void deliver(Effect effect,LivingEntity actor,Entity direct,Vec3 at,ItemStack stack,java.util.function.Consumer<Vec3> feedback){
        if(effect.target().mode()==Target.BLOCK||effect.target().mode()==Target.POINT){
            NexusAbilityEffects.apply(effect.action(),actor,null,at,stack);feedback.accept(at);return;
        }
        java.util.function.Consumer<Entity> apply=victim->{NexusAbilityEffects.apply(effect.action(),actor,victim,at,stack);feedback.accept(victim.position());};
        if(effect.target().mode()==Target.ALL||effect.target().mode()==Target.FARTHEST||effect.target().mode()==Target.RANDOM||(effect.position().range()>32&&(effect.target().mode()==Target.NEAREST||(effect.target().mode()==Target.DIRECT&&(!validDirect(effect.target(),actor,direct))))))
            NexusAbilityJobs.targets(actor,effect.target(),direct,at,effect.position().range(),apply);
        else for(var victim:targets(effect.target(),actor,direct,at,effect.position().range()))apply.accept(victim);
    }

    static Vec3 position(PositionSpec spec,LivingEntity actor,Entity direct,Vec3 hit){
        Vec3 at=switch(spec.mode()){
            case OWNER->actor instanceof OwnableEntity own&&own.getOwner()!=null?own.getOwner().position():actor.position();
            case BEHIND->actor.position().subtract(actor.getLookAngle().scale(spec.range()));
            case LEFT->actor.position().add(new Vec3(actor.getLookAngle().z,0,-actor.getLookAngle().x).scale(spec.range()));
            case RIGHT->actor.position().add(new Vec3(-actor.getLookAngle().z,0,actor.getLookAngle().x).scale(spec.range()));
            case VELOCITY->actor.position().add(actor.getDeltaMovement().normalize().scale(spec.range()));
            case VECTOR_TO_TARGET->direct==null?actor.position():actor.position().add(direct.position().subtract(actor.position()).normalize().scale(spec.range()));
            case SELF_FEET->actor.position();case SELF_EYE->actor.getEyePosition();case HIT_POINT->hit==null?actor.position():hit;
            case TARGET->direct==null?actor.position():direct.position();case AIM->aim(actor,spec.range());
            case NEAREST->{var list=targets(new TargetSpec(Target.NEAREST,Filter.LIVING),actor,direct,actor.position(),spec.range());yield list.isEmpty()?actor.position():list.getFirst().position();}
            case RANDOM_RING->{double angle=actor.getRandom().nextDouble()*Math.PI*2;yield actor.position().add(Math.cos(angle)*spec.range(),0,Math.sin(angle)*spec.range());}
            case ABOVE->actor.position().add(0,spec.range(),0);case BELOW->actor.position().add(0,-spec.range(),0);
            case LOCAL_OFFSET->actor.position().add(actor.getLookAngle().scale(spec.range()));
        };
        return offset(spec,actor,at);
    }
    static Vec3 offset(PositionSpec spec,LivingEntity actor,Vec3 at){
        var forward=actor.getLookAngle();var right=new Vec3(-forward.z,0,forward.x).normalize();
        return bounded(at.add(right.scale(spec.x())).add(0,spec.y(),0).add(forward.scale(spec.z())),(ServerLevel)actor.level());
    }
    static Vec3 bounded(Vec3 at,ServerLevel level){return new Vec3(Math.clamp(Double.isNaN(at.x)?0:at.x,-29999984,29999984),Math.clamp(Double.isNaN(at.y)?0:at.y,-20000000,20000000),Math.clamp(Double.isNaN(at.z)?0:at.z,-29999984,29999984));}
    private static Vec3 aim(LivingEntity actor,double range){
        var level=(ServerLevel)actor.level();var view=new LoadedCollisionView(level);Vec3 last=actor.getEyePosition();
        for(int i=1;i<=64&&i*.5<=range;i++){var at=actor.getEyePosition().add(actor.getLookAngle().scale(i*.5));var pos=BlockPos.containing(at);if(!level.hasChunkAt(pos))return last;if(!view.getBlockState(pos).getCollisionShape(view,pos).isEmpty())return at;last=at;}return last;
    }
    private static List<Entity> targets(TargetSpec spec,LivingEntity actor,Entity direct,Vec3 at,double range){
        if(spec.mode()==Target.SELF)return List.of(actor);
        if(spec.mode()==Target.OWNER)return actor instanceof OwnableEntity own&&own.getOwner()!=null?List.of(own.getOwner()):List.of(actor);
        if(spec.mode()==Target.VEHICLE)return actor.getVehicle()!=null?List.of(actor.getVehicle()):List.of(actor);
        if(spec.mode()==Target.PASSENGERS)return actor.getPassengers().isEmpty()?List.of(actor):actor.getPassengers();
        if(spec.mode()==Target.DIRECT&&validDirect(spec,actor,direct))return List.of(direct);
        int limit=spec.mode()==Target.ALL?8:1;
        double radius=range;
        Comparator<Entity> order=Comparator.comparingDouble(e->e.position().distanceToSqr(at));
        var nearest=new PriorityQueue<Entity>(limit,order.reversed());
        // Query native spatial sections, retaining only the closest eight.
        // Reject appends so a dense crowd cannot allocate an unbounded result list
        // or hide a closer valid target behind an arbitrary collection cap.
        ((ServerLevel)actor.level()).getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Entity.class),
                AABB.ofSize(at,radius*2,radius*2,radius*2),e->{
                    if(e!=actor&&matches(spec.filter(),e)&&e.isAlive()&&e.position().distanceToSqr(at)<=radius*radius){
                        if(nearest.size()<limit)nearest.add(e);
                        else if(order.compare(e,nearest.peek())<0){nearest.poll();nearest.add(e);}
                    }
                    return false;
                },new ArrayList<Entity>(0),1);
        return nearest.stream().sorted(order).toList();
    }
    private static boolean validDirect(TargetSpec spec,LivingEntity actor,Entity direct){return direct!=null&&direct.level()==actor.level()&&direct.isAlive()&&!direct.isRemoved()&&matches(spec.filter(),direct);}
    static boolean matches(Filter filter,Entity entity){return switch(filter){case AGEABLE->entity instanceof AgeableMob;case SHEARABLE->entity instanceof Shearable;case NEUTRAL->entity instanceof NeutralMob;case LEASHABLE->entity instanceof Leashable;case ANIMAL->entity instanceof net.minecraft.world.entity.animal.Animal;case TAMED->entity instanceof OwnableEntity own&&own.getOwner()!=null;case UNDEAD->entity instanceof LivingEntity living&&living.isInvertedHealAndHarm();case PROJECTILE->entity instanceof net.minecraft.world.entity.projectile.Projectile;case ITEM->entity instanceof net.minecraft.world.entity.item.ItemEntity;case VEHICLE->entity instanceof net.minecraft.world.entity.vehicle.VehicleEntity;case ANY->true;case LIVING->entity instanceof LivingEntity;case MOB->entity instanceof Mob;case HOSTILE->entity instanceof net.minecraft.world.entity.monster.Enemy;case PLAYER->entity instanceof net.minecraft.world.entity.player.Player;};}
}
