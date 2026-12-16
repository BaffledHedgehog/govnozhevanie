package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.*;
import net.minecraft.core.BlockPos;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Bounded synchronous dispatch. Activation never consumes or cancels native interactions. */
public final class NexusAbilityRuntime {
    private static final ThreadLocal<Boolean> ACTIVE=ThreadLocal.withInitial(()->false);
    private static final Map<LivingEntity,Budget> BUDGETS=new WeakHashMap<>();
    private static final class Budget {
        long tick;int spent;
        final LinkedHashMap<NexusAbility,Long> cooldowns=new LinkedHashMap<>(){protected boolean removeEldestEntry(Map.Entry<NexusAbility,Long> e){return size()>32;}};
    }
    private NexusAbilityRuntime() {}
    public static void initialize(){ServerLifecycleEvents.SERVER_STOPPED.register(s->BUDGETS.clear());NexusAbilityEffects.initialize();}
    public static boolean hasAbilities(LivingEntity actor){
        if(!NexusMobAbilities.abilities(actor).isEmpty())return true;
        for(var slot:EquipmentSlot.values())if(actor.getItemBySlot(slot).has(Content.NEXUS_ABILITY))return true;
        if(actor instanceof ServerPlayer player)for(int i=0;i<Math.min(41,player.getInventory().getContainerSize());i++)if(player.getInventory().getItem(i).has(Content.NEXUS_ABILITY))return true;
        return false;
    }
    public static void fire(String event,LivingEntity actor,Entity target,Vec3 point,ItemStack active){fire(event,actor,target,point,active,0);}
    public static void fire(String event,LivingEntity actor,Entity target,Vec3 point,ItemStack active,double amount){
        if(ACTIVE.get()||actor.isRemoved()||!(actor.level() instanceof ServerLevel level))return;
        if(active!=null&&!active.has(Content.NEXUS_ABILITY)&&NexusMobAbilities.abilities(actor).isEmpty())return;
        if(active==null&&!hasAbilities(actor))return;
        var budget=BUDGETS.computeIfAbsent(actor,k->new Budget());long now=level.getGameTime();if(budget.tick!=now){budget.tick=now;budget.spent=0;}if(budget.spent>=2)return;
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
                if(event.equals("tick_inventory")&&actor instanceof ServerPlayer player)for(int i=0;i<Math.min(41,player.getInventory().getContainerSize());i++){
                    int size=Math.min(41,player.getInventory().getContainerSize());var stack=player.getInventory().getItem((i+(int)Math.floorMod(now/20,size))%size);if(seen.add(stack))dispatch(event,actor,target,point,stack,stack.get(Content.NEXUS_ABILITY),amount,budget,now);
                }
            }
            var innate=NexusMobAbilities.abilities(actor);for(int i=0;i<innate.size();i++)dispatch(event,actor,target,point,ItemStack.EMPTY,innate.get((i+(int)Math.floorMod(now/20,innate.size()))%innate.size()),amount,budget,now);
        }finally{ACTIVE.remove();}
    }
    private static void dispatch(String event,LivingEntity actor,Entity direct,Vec3 point,ItemStack stack,NexusAbility ability,double amount,Budget budget,long now){
        if(ability==null||!ability.trigger().equals(event)||budget.spent>=2||budget.cooldowns.getOrDefault(ability,0L)>now)return;
        if(!stack.isEmpty()&&!NexusAbilityTriggers.compatible(event,stack))return;
        var c=ability.conditions();double health=actor.getHealth()/Math.max(.001,actor.getMaxHealth());
        if(health<c.minHealth()||health>c.maxHealth()||amount<c.minAmount())return;
        boolean flag=switch(c.flag()){case ANY->true;case SNEAKING->actor.isShiftKeyDown();case WET->actor.isInWater();case BURNING->actor.isOnFire();case AIRBORNE->!actor.onGround();};
        if(!flag||actor.getRandom().nextDouble()>=c.chance())return;
        budget.spent++;budget.cooldowns.put(ability,now+Math.max(ability.cooldownTicks(),event.startsWith("tick")?20:1));
        for(var effect:ability.effects()){
            Vec3 at=position(effect.position(),actor,direct,point);
            if(effect.target().mode()==Target.BLOCK||effect.target().mode()==Target.POINT)NexusAbilityEffects.apply(effect.action(),actor,null,at,stack);
            else for(var victim:targets(effect.target(),actor,direct,at,effect.position().range()))NexusAbilityEffects.apply(effect.action(),actor,victim,at,stack);
        }
    }
    static Vec3 position(PositionSpec spec,LivingEntity actor,Entity direct,Vec3 hit){
        Vec3 at=switch(spec.mode()){
            case SELF_FEET->actor.position();case SELF_EYE->actor.getEyePosition();case HIT_POINT->hit==null?actor.position():hit;
            case TARGET->direct==null?actor.position():direct.position();case AIM->aim(actor,spec.range());
            case NEAREST->{var list=targets(new TargetSpec(Target.NEAREST,Filter.LIVING),actor,direct,actor.position(),spec.range());yield list.isEmpty()?actor.position():list.getFirst().position();}
            case RANDOM_RING->{double angle=actor.getRandom().nextDouble()*Math.PI*2;yield actor.position().add(Math.cos(angle)*spec.range(),0,Math.sin(angle)*spec.range());}
            case ABOVE->actor.position().add(0,spec.range(),0);case BELOW->actor.position().add(0,-spec.range(),0);
            case LOCAL_OFFSET->actor.position().add(actor.getLookAngle().scale(spec.range()));
        };
        var forward=actor.getLookAngle();var right=new Vec3(-forward.z,0,forward.x).normalize();
        return at.add(right.scale(spec.x())).add(0,spec.y(),0).add(forward.scale(spec.z()));
    }
    private static Vec3 aim(LivingEntity actor,double range){
        var level=(ServerLevel)actor.level();var view=new LoadedCollisionView(level);Vec3 last=actor.getEyePosition();
        for(int i=1;i<=64&&i*.5<=range;i++){var at=actor.getEyePosition().add(actor.getLookAngle().scale(i*.5));var pos=BlockPos.containing(at);if(!level.hasChunkAt(pos))return last;if(!view.getBlockState(pos).getCollisionShape(view,pos).isEmpty())return at;last=at;}return last;
    }
    private static List<Entity> targets(TargetSpec spec,LivingEntity actor,Entity direct,Vec3 at,double range){
        if(spec.mode()==Target.SELF)return List.of(actor);
        if(spec.mode()==Target.DIRECT&&direct!=null&&direct.level()==actor.level()&&direct.isAlive()&&matches(spec.filter(),direct))return List.of(direct);
        int limit=spec.mode()==Target.ALL?8:1;
        double radius=Math.min(32,range);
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
    private static boolean matches(Filter filter,Entity entity){return switch(filter){case ANY->true;case LIVING->entity instanceof LivingEntity;case MOB->entity instanceof Mob;case HOSTILE->entity instanceof net.minecraft.world.entity.monster.Enemy;case PLAYER->entity instanceof net.minecraft.world.entity.player.Player;};}
}
