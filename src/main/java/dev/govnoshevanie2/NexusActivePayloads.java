package dev.govnoshevanie2;

import java.util.ArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import static dev.govnoshevanie2.NexusAbility.*;
import static dev.govnoshevanie2.NexusActiveActionCatalog.Payload;

/** Payloads reuse native primitives; delivery, visibility and scheduling belong to NexusActiveActions. */
final class NexusActivePayloads {
    private NexusActivePayloads() {}

    static void apply(NexusActiveActionCatalog.Definition definition,ActionSpec action,LivingEntity actor,
                      LivingEntity target,Vec3 origin,ItemStack item){
        if(!(actor.level() instanceof ServerLevel level)||target==null||target.isRemoved()||!target.isAlive()||target.level()!=level)return;
        var p=action.parameters();double power=Math.min(Float.MAX_VALUE,p.power());
        int amplifier=(int)Math.min(Integer.MAX_VALUE,Math.floor(Math.log1p(p.power())/Math.log(2)));
        switch(definition.payload()){
            case IMPACT->{damage(actor,target,power,false);impulse(target,target.position().subtract(actor.position()),Math.log1p(power)*.15);}
            case ARCANE->{damage(actor,target,power,true);effect(target,MobEffects.GLOWING,p.duration(),0);}
            case EMBER->{damage(actor,target,power*.65,false);primitive(Kind.FIRE,actor,target,origin,item,p,0);}
            case FROST->{primitive(Kind.FREEZE,actor,target,origin,item,p,0);effect(target,MobEffects.SLOWNESS,p.duration(),amplifier);damage(actor,target,power*.5,false);}
            case THUNDER->{damage(actor,target,power,true);effect(target,MobEffects.WEAKNESS,p.duration(),amplifier);level.sendParticles(ParticleTypes.ELECTRIC_SPARK,target.getX(),target.getY()+target.getBbHeight()*.5,target.getZ(),4,.2,.3,.2,.03);}
            case VENOM->{damage(actor,target,power*.4,false);effect(target,MobEffects.POISON,p.duration(),amplifier);}
            case WITHER->{effect(target,MobEffects.WITHER,p.duration(),amplifier);effect(target,MobEffects.WEAKNESS,p.duration(),amplifier);}
            case RUPTURE->{double missing=Math.max(0,1-target.getHealth()/Math.max(.001,target.getMaxHealth()));damage(actor,target,power*(1+missing),false);effect(target,MobEffects.SLOWNESS,p.duration(),0);}
            case EXECUTION->{double fraction=target.getHealth()/Math.max(.001,target.getMaxHealth());damage(actor,target,power*(fraction<=.25?2:1),false);effect(target,MobEffects.GLOWING,p.duration(),0);}
            case LIFE_SIPHON->{double dealt=damage(actor,target,power,true);actor.heal(asFloat(dealt*.5));}
            case HUNGER_SIPHON->{double dealt=damage(actor,target,power*.5,false);siphonFood(actor,target,power,dealt);}
            case BOUNTY->{boolean alive=target.isAlive();damage(actor,target,power,false);if(alive&&!target.isAlive()&&actor instanceof Player player)player.giveExperiencePoints(integer(1+power));}
            case GRAVITY->{impulse(target,origin.subtract(target.position()),Math.log1p(power)*.2);effect(target,MobEffects.SLOWNESS,p.duration(),amplifier);}
            case REPULSION->{damage(actor,target,power*.5,false);impulse(target,target.position().subtract(origin),Math.log1p(power)*.3);}
            case UPLIFT->{impulse(target,new Vec3(0,1,0),Math.log1p(power)*.25);effect(target,MobEffects.SLOWNESS,p.duration(),amplifier);}
            case DOWNDRAFT->{impulse(target,new Vec3(0,-1,0),Math.log1p(power)*.25);damage(actor,target,power*.5,false);}
            case DISARM->{modifier(definition,level,target,Attributes.ATTACK_DAMAGE,-power/(10+power),AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,p.duration());effect(target,MobEffects.WEAKNESS,p.duration(),amplifier);}
            case ARMOR_REND->{modifier(definition,level,target,Attributes.ARMOR,-power,AttributeModifier.Operation.ADD_VALUE,p.duration());damage(actor,target,power*.5,false);}
            case MOMENTUM->{double speed=actor.getDeltaMovement().length();damage(actor,target,power*(1+speed),false);impulse(target,actor.getLookAngle(),Math.log1p(power)*.1);}
            case SKY_BREAKER->{double bonus=target.onGround()?1:1+Math.abs(target.getDeltaMovement().y);damage(actor,target,power*bonus,false);impulse(target,new Vec3(0,-1,0),Math.log1p(power)*.2);}
            case IMMOLATION->{double seconds=Math.max(0,target.getRemainingFireTicks())/20.0;target.clearFire();damage(actor,target,power*(1+seconds/10),true);}
            case SHATTER->{double frozen=Math.max(0,target.getTicksFrozen())/140.0;target.setTicksFrozen(0);damage(actor,target,power*(1+frozen),false);}
            case PURGE->{removeEffects(target,true);damage(actor,target,power*.5,true);}
            case STASIS->{primitive(Kind.STOP_MOTION,actor,target,origin,item,p,0);effect(target,MobEffects.SLOWNESS,p.duration(),amplifier);effect(target,MobEffects.WEAKNESS,p.duration(),amplifier);}
            case MEND->{primitive(Kind.HEAL,actor,target,origin,item,p,power);target.removeEffect(MobEffects.POISON);target.removeEffect(MobEffects.WITHER);}
            case REJUVENATE->{primitive(Kind.HEAL,actor,target,origin,item,p,power*.5);effect(target,MobEffects.REGENERATION,p.duration(),amplifier);}
            case BULWARK->{primitive(Kind.ABSORPTION,actor,target,origin,item,p,power);effect(target,MobEffects.RESISTANCE,p.duration(),amplifier);}
            case HASTE->{effect(target,MobEffects.HASTE,p.duration(),amplifier);effect(target,MobEffects.SPEED,p.duration(),amplifier);}
            case RESILIENCE->{effect(target,MobEffects.REGENERATION,p.duration(),amplifier);effect(target,MobEffects.FIRE_RESISTANCE,p.duration(),0);}
            case CLEANSE->{removeEffects(target,false);target.clearFire();primitive(Kind.HEAL,actor,target,origin,item,p,power*.25);}
            case RENEWAL->{target.setAirSupply(target.getMaxAirSupply());target.setTicksFrozen(0);effect(target,MobEffects.WATER_BREATHING,p.duration(),0);}
            case FEATHER->{impulse(target,new Vec3(0,1,0),Math.log1p(power)*.15);effect(target,MobEffects.SLOW_FALLING,p.duration(),0);}
            case VEIL->{effect(target,MobEffects.INVISIBILITY,p.duration(),0);effect(target,MobEffects.SPEED,p.duration(),amplifier);}
            case VITALITY->{modifier(definition,level,target,Attributes.MAX_HEALTH,power,AttributeModifier.Operation.ADD_VALUE,p.duration());primitive(Kind.HEAL,actor,target,origin,item,p,power);}
            case FORTIFY->{modifier(definition,level,target,Attributes.ARMOR,power,AttributeModifier.Operation.ADD_VALUE,p.duration());modifier(definition,level,target,Attributes.KNOCKBACK_RESISTANCE,power/(10+power),AttributeModifier.Operation.ADD_VALUE,p.duration());}
            case FURY->{modifier(definition,level,target,Attributes.ATTACK_DAMAGE,power,AttributeModifier.Operation.ADD_VALUE,p.duration());modifier(definition,level,target,Attributes.ATTACK_SPEED,power*.05,AttributeModifier.Operation.ADD_VALUE,p.duration());}
            case REFLECT->{reflect(actor,target,origin,p);primitive(Kind.ABSORPTION,actor,target,origin,item,p,power*.5);}
            case RECALL->{Vec3 destination=origin.distanceToSqr(target.position())>.25?origin:actor.position().add(actor.getLookAngle().scale(1.5));primitive(Kind.TELEPORT,actor,target,destination,item,p,0);effect(target,MobEffects.SLOW_FALLING,p.duration(),0);}
            case PHASE_STEP->{Vec3 destination=target.position().add(target.getLookAngle().scale(p.radius()));primitive(Kind.TELEPORT,actor,target,destination,item,p,0);effect(target,MobEffects.SLOW_FALLING,p.duration(),0);}
            case RESUPPLY->{repairEquipment(target,power);if(target instanceof Player){primitive(Kind.FOOD,actor,target,origin,item,p,power);primitive(Kind.SATURATION,actor,target,origin,item,p,power);}primitive(Kind.HEAL,actor,target,origin,item,p,power*.25);}
        }
    }

    private static double damage(LivingEntity actor,LivingEntity target,double amount,boolean magic){
        var level=(ServerLevel)actor.level();double before=(double)target.getHealth()+target.getAbsorptionAmount();
        target.hurtServer(level,magic?level.damageSources().indirectMagic(actor,actor):level.damageSources().mobAttack(actor),asFloat(amount));
        return Math.max(0,before-target.getHealth()-target.getAbsorptionAmount());
    }
    private static void primitive(Kind kind,LivingEntity actor,LivingEntity target,Vec3 at,ItemStack item,Parameters source,double power){
        NexusAbilityEffects.apply(new ActionSpec(kind,Identifier.withDefaultNamespace("stone"),new Parameters(Math.max(0,power),source.duration(),source.radius(),1)),actor,target,at,item);
    }
    private static void effect(LivingEntity target,Holder<MobEffect> effect,int ticks,int amplifier){target.addEffect(new MobEffectInstance(effect,ticks,amplifier));}
    private static void impulse(LivingEntity target,Vec3 direction,double strength){
        if(direction.lengthSqr()<1e-10)return;
        var velocity=direction.normalize().scale(Math.min(Float.MAX_VALUE,strength));target.push(velocity.x,velocity.y,velocity.z);target.syncVelocity=true;
    }
    private static void modifier(NexusActiveActionCatalog.Definition definition,ServerLevel level,LivingEntity target,Holder<Attribute> attribute,double amount,AttributeModifier.Operation operation,int ticks){
        var instance=target.getAttribute(attribute);if(instance==null)return;
        var key=attribute.unwrapKey().orElseThrow().identifier();
        var id=Govnoshevanie2.id("ability/active/"+definition.payload().name().toLowerCase(java.util.Locale.ROOT)+"/"+key.getPath());
        instance.removeModifier(id);instance.addTransientModifier(new AttributeModifier(id,amount,operation));
        NexusAbilityEffects.trackExpiry(level,target,attribute,id,level.getServer().overworld().getGameTime()+ticks);
    }
    private static void removeEffects(LivingEntity target,boolean beneficial){
        var ids=new ArrayList<Holder<MobEffect>>();for(var effect:target.getActiveEffects())if(effect.getEffect().value().isBeneficial()==beneficial)ids.add(effect.getEffect());
        ids.forEach(target::removeEffect);
    }
    private static void siphonFood(LivingEntity actor,LivingEntity target,double power,double dealt){
        double nutrition=dealt*.25,saturation=0;
        if(target instanceof Player player){
            var food=player.getFoodData();int before=food.getFoodLevel();float sat=food.getSaturationLevel();
            food.setFoodLevel(Math.max(0,before-integer(power)));food.setSaturation(Math.max(0,sat-asFloat(power)));
            nutrition=before-food.getFoodLevel();saturation=sat-food.getSaturationLevel();
        }
        if(actor instanceof Player player){
            var food=player.getFoodData();food.setFoodLevel((int)Math.min(20,food.getFoodLevel()+nutrition));
            food.setSaturation((float)Math.min(food.getFoodLevel(),food.getSaturationLevel()+saturation));
        }
    }
    private static void repairEquipment(LivingEntity target,double power){
        for(var slot:EquipmentSlot.values()){var stack=target.getItemBySlot(slot);if(stack.isDamageableItem())stack.setDamageValue((int)Math.max(0,stack.getDamageValue()-power));}
    }
    private static void reflect(LivingEntity actor,LivingEntity target,Vec3 origin,Parameters p){
        NexusAbilityJobs.targets(actor,new TargetSpec(Target.ALL,Filter.PROJECTILE),null,target.position(),p.radius(),entity->{
            if(!target.isAlive()||target.isRemoved()||target.level()!=actor.level()||actor.isRemoved())return;
            if(!(entity instanceof Projectile projectile)||projectile.getOwner()==target||projectile.getOwner()==actor)return;
            var owner=projectile.getOwner();Vec3 direction=owner!=null?owner.getEyePosition().subtract(projectile.position()):projectile.getDeltaMovement().scale(-1);
            if(direction.lengthSqr()<1e-10)direction=target.getLookAngle();
            double speed=projectile.getDeltaMovement().length();projectile.setOwner(target);NexusArtifactProjectiles.reflected(projectile,target);projectile.setDeltaMovement(direction.normalize().scale(speed));projectile.syncVelocity=true;
        });
    }
    private static int integer(double value){return (int)Math.min(Integer.MAX_VALUE,Math.max(0,value));}
    private static float asFloat(double value){return Double.isNaN(value)?0:(float)Math.min(Float.MAX_VALUE,Math.max(0,value));}

    static double utility(Payload payload,Parameters p){
        double power=Math.min(Float.MAX_VALUE,p.power()),amp=Math.floor(Math.log1p(p.power())/Math.log(2)),time=Math.min(1,p.duration()/200.0);
        double damage=power/4,heal=Math.min(20,power)/4,status=(amp+1)*time;
        double result=switch(payload){
            case IMPACT,REPULSION,MOMENTUM,SKY_BREAKER->damage+Math.log1p(power)*.2;
            case ARCANE,THUNDER->damage+.1*time;
            case EMBER->damage*.65+time;
            case FROST->damage*.5+status;
            case VENOM->damage*.4+Math.abs(NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("poison"),amp))*time;
            case WITHER->(Math.abs(NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("wither"),amp))+amp+1)*time;
            case RUPTURE,EXECUTION,IMMOLATION,SHATTER->damage*1.5;
            case LIFE_SIPHON->damage+heal*.5;
            case HUNGER_SIPHON->damage*.5+Math.min(20,power)/8;
            case BOUNTY->damage+Math.min(Integer.MAX_VALUE,1+power)/200;
            case GRAVITY,UPLIFT->Math.log1p(power)*.2+status;
            case DOWNDRAFT->damage*.5+Math.log1p(power)*.2;
            case DISARM->power/(10+power)*2*time+status;
            case ARMOR_REND->Math.min(15,power)/3*time+damage*.5;
            case PURGE->.5+damage*.5;
            case STASIS->.25+status*2;
            case MEND->heal+.25;
            case REJUVENATE->heal*.5+NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("regeneration"),amp)*time;
            case BULWARK->power/4+NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("resistance"),amp)*time;
            case HASTE->status*2;
            case RESILIENCE->(NexusAbilityMetrics.potion(Identifier.withDefaultNamespace("regeneration"),amp)+1.5)*time;
            case CLEANSE->.5+heal*.25;
            case RENEWAL->.75*time+.25;
            case FEATHER->.75*time+Math.log1p(power)*.1;
            case VEIL->.75*time+status;
            case VITALITY->power/4*time+heal;
            case FORTIFY->Math.min(15,power)/3*time+Math.min(1,power/(10+power))*2*time;
            case FURY->power/4*time+power*.05/.4*time;
            case REFLECT->power/8+.5;
            case RECALL,PHASE_STEP->Math.log1p(p.radius())/2+.75*time;
            case RESUPPLY->Math.min(20,power)/4+Math.min(1000,power)/20+heal*.25;
        };
        return Double.isNaN(result)?0:Math.min(Double.MAX_VALUE,Math.max(0,result));
    }
}
