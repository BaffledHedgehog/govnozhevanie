package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import static dev.govnoshevanie2.NexusAbility.*;

/** Native effect insertion, refresh and instantaneous potion entrypoints. */
final class NexusRelicEffectChecks {
    static void run(ServerLevel level,List<String> checks){
        var actor=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        var attacker=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        var cart=EntityTypes.MINECART.create(level,EntitySpawnReason.COMMAND);
        require(actor!=null&&attacker!=null&&cart!=null,"effect fixture native actors");
        var pos=Vec3.atCenterOf(level.getRespawnData().pos()).add(0,12,0);
        actor.setPos(pos);attacker.setPos(pos.add(1,0,0));cart.setPos(pos);
        actor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
        long oldTime=level.getGameTime();var clock=(net.minecraft.world.level.storage.ServerLevelData)level.getLevelData();
        net.minecraft.server.level.ServerPlayer player=null;
        try{
            reset(actor);harm(level,actor,0);require(actor.getHealth()==94,"baseline native instant harm must deal six damage");
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"instant_damage",1));
            reset(actor);harm(level,actor,0);require(actor.getHealth()==94,"mounted protection activated while unmounted");
            require(actor.startRiding(cart,true,false),"native mounted state fixture");
            reset(actor);NexusAbilityTriggers.timers(actor);harm(level,actor,0);
            require(actor.getHealth()==100,"empty cleansing timer consumed the real instant-harm proc");
            reset(actor);harm(level,actor,0);require(actor.getHealth()==94,"instant-harm protection lost its shared cooldown");
            clock.setGameTime(oldTime+20);reset(actor);harm(level,actor,30);
            require(actor.getHealth()==100,"high-amplifier native instant harm bypassed cleansing");
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"instant_damage",0));
            clock.setGameTime(oldTime+40);reset(actor);harm(level,actor,0);require(actor.getHealth()==94,"zero-chance protection still blocked harm");
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"instant_damage",1));
            clock.setGameTime(oldTime+60);reset(actor);
            require(actor.addEffect(new MobEffectInstance(MobEffects.POISON,200,0)),"unrelated effect was incorrectly blocked");
            harm(level,actor,0);require(actor.getHealth()==100,"unrelated effect consumed instant-harm protection cooldown");
            actor.removeAllEffects();clock.setGameTime(oldTime+80);
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"poison",1));
            require(!actor.addEffect(new MobEffectInstance(MobEffects.POISON,200,0))&&!actor.hasEffect(MobEffects.POISON),"regular poison reached the active effect map");
            actor.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
            actor.forceAddEffect(new MobEffectInstance(MobEffects.POISON,200,0),null);
            require(actor.hasEffect(MobEffects.POISON),"old-effect refresh fixture baseline");
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"poison",1));
            clock.setGameTime(oldTime+100);
            var positioned=actor.getMainHandItem().get(Content.NEXUS_ABILITY);var oldEffect=positioned.effects().getFirst();
            actor.getMainHandItem().set(Content.NEXUS_ABILITY,new NexusAbility(positioned.trigger(),positioned.conditions(),List.of(new Effect(
                    new PositionSpec(Position.SELF_FEET,1000000,0,1000000,12),oldEffect.target(),oldEffect.action())),positioned.cooldownTicks()));
            require(!actor.addEffect(new MobEffectInstance(MobEffects.POISON,800,3))&&!actor.hasEffect(MobEffects.POISON),"effect refresh was not cleansed before insertion");
            actor.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
            double speed=actor.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            actor.forceAddEffect(new MobEffectInstance(MobEffects.SLOWNESS,200,0),null);
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"slowness",1));
            clock.setGameTime(oldTime+120);actor.forceAddEffect(new MobEffectInstance(MobEffects.SLOWNESS,800,3),null);
            require(!actor.hasEffect(MobEffects.SLOWNESS)&&Math.abs(actor.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)-speed)<1e-8,
                    "forced refresh installed slowness attributes before cleansing");
            clock.setGameTime(oldTime+140);
            require(actor.addEffect(new MobEffectInstance(MobEffects.SPEED,200,0)),"unrelated beneficial effect blocked");
            require(!actor.addEffect(new MobEffectInstance(MobEffects.SLOWNESS,200,0)),"beneficial effect consumed slowness protection");
            actor.removeAllEffects();clock.setGameTime(oldTime+160);
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("use_air",Kind.CLEAR_EFFECT,"instant_damage",1));
            reset(actor);harm(level,actor,0);require(actor.getHealth()==94,"manual cleansing became automatic immunity");
            actor.setItemSlot(EquipmentSlot.MAINHAND,relic("tick_mounted",Kind.CLEAR_EFFECT,"instant_damage",1));
            clock.setGameTime(oldTime+180);reset(actor);
            var poisonAttack=new ItemStack(Items.AMETHYST_SHARD);
            poisonAttack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                    new PositionSpec(Position.TARGET,0,0,0,12),new TargetSpec(Target.DIRECT,Filter.LIVING),
                    new ActionSpec(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("instant_damage"),new Parameters(0,1,1,1)))),1));
            NexusAbilityRuntime.fire("use_air",attacker,actor,actor.position(),poisonAttack);
            require(!actor.hasEffect(MobEffects.INSTANT_DAMAGE)&&actor.getHealth()==100,"Nexus nested cast bypassed another actor's passive cleanse");
            actor.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);clock.setGameTime(oldTime+200);
            var innate=relic("tick_mounted",Kind.CLEAR_EFFECT,"instant_damage",1).get(Content.NEXUS_ABILITY);
            NexusMobAbilities.attach(actor,List.of(innate),0);reset(actor);harm(level,actor,0);
            require(actor.getHealth()==100,"innate mob cleanse failed");actor.stopRiding();
            player=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2EffectInv"));
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);player.setPos(pos);
            // Fabric's FakePlayer does not mount. Mounted state is tested on the
            // real cow above; use an unconditional timer to isolate inventory scope.
            player.getInventory().setItem(9,relic("tick",Kind.CLEAR_EFFECT,"instant_damage",1));
            // FakePlayer also suppresses damage; assert the real interception result
            // for inventory scope. Ordinary/high instant HP loss is tested on cow.
            require(!NexusAbilityRuntime.cancelIncomingEffect(player,MobEffects.INSTANT_DAMAGE),"unequipped timer relic protected from inventory");
            player.getInventory().setItem(9,relic("tick_inventory",Kind.CLEAR_EFFECT,"instant_damage",1));
            require(NexusAbilityRuntime.cancelIncomingEffect(player,MobEffects.INSTANT_DAMAGE),"explicit inventory-triggered passive cleanse did not work");
            checks.add("incoming relic cleanses: native low/high instant harm before damage; mounting/chance/cooldown preserved; idle timers and unrelated effects never consume proc; regular/forced refresh prevented before attributes; nested Nexus sources, innate mobs and explicit inventory triggers");
        }finally{
            if(player!=null){player.stopRiding();player.discard();}actor.stopRiding();actor.discard();attacker.discard();cart.discard();clock.setGameTime(oldTime);
        }
    }
    private static ItemStack relic(String event,Kind kind,String id,double chance){
        var stack=new ItemStack(Items.AMETHYST_SHARD);
        stack.set(Content.NEXUS_ABILITY,new NexusAbility(event,new Conditions(chance,0,1,0,Flag.ANY),List.of(new Effect(
                new PositionSpec(Position.SELF_FEET,0,0,0,12),new TargetSpec(Target.SELF,Filter.LIVING),
                new ActionSpec(kind,Identifier.withDefaultNamespace(id),new Parameters(0,40,1,1)))),4));return stack;
    }
    private static void harm(ServerLevel level,LivingEntity actor,int amplifier){MobEffects.INSTANT_DAMAGE.value().applyInstantaneousEffect(level,null,null,actor,amplifier,1);}
    private static void reset(LivingEntity actor){actor.setHealth(actor.getMaxHealth());actor.setInvulnerableTime(0);actor.damageCooldownTime=0;}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
