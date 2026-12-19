package dev.govnoshevanie2;

import net.minecraft.network.chat.Component;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import java.util.ArrayList;
import java.util.List;
import static dev.govnoshevanie2.NexusRelicLore.*;

/** Concrete payload facts for all 200 named combinations; no opaque power or pulse counts. */
final class NexusActiveActionLore {
    private NexusActiveActionLore() {}
    static List<Component> describe(NexusAbility.ActionSpec action) {
        var d=NexusActiveActionCatalog.find(action.registryId());var rows=new ArrayList<Component>();
        if(d==null)return rows;
        var p=action.parameters();double power=Math.min(Float.MAX_VALUE,p.power()),log=Math.log1p(power);
        double amp=Math.floor(Math.log1p(p.power())/Math.log(2));
        rows.add(Content.description(d.nameKey()));
        rows.add(row(d.beneficial()?"active.friendly":"active.hostile"));
        switch(d.delivery()) {
            case BOLT -> rows.add(row("active.bolt",n(p.radius()),n(.15+.1*Math.log1p(p.radius()))));
            case CONE -> rows.add(row("active.cone",n(p.radius())));
            case NOVA -> rows.add(row("active.nova",n(p.radius())));
            case CHAIN -> rows.add(row("active.chain",p.count(),n(p.radius())));
            case RUNE -> {rows.add(row("active.rune",n(p.radius()),n(p.duration()/20.0)));rows.add(row("active.rune_arm",n(Math.max(1,p.duration()/10)/20.0)));}
        }
        if(d.delivery()!=NexusActiveActionCatalog.Delivery.CHAIN&&p.count()>1)rows.add(row("active.repeat",p.count()));
        int payloadStart=rows.size();
        switch(d.payload()) {
            case IMPACT -> {damage(rows,power,false);positive(rows,"active.push",log*.15);}
            case ARCANE -> {damage(rows,power,true);potion(rows,MobEffects.GLOWING,0,p.duration());}
            case EMBER -> {damage(rows,power*.65,false);rows.add(row("fire",n(p.duration()/20.0)));}
            case FROST -> {damage(rows,power*.5,false);rows.add(row("freeze",p.duration()));potion(rows,MobEffects.SLOWNESS,amp,p.duration());}
            case THUNDER -> {damage(rows,power,true);potion(rows,MobEffects.WEAKNESS,amp,p.duration());}
            case VENOM -> {damage(rows,power*.4,false);potion(rows,MobEffects.POISON,amp,p.duration());}
            case WITHER -> {potion(rows,MobEffects.WITHER,amp,p.duration());potion(rows,MobEffects.WEAKNESS,amp,p.duration());}
            case RUPTURE -> {if(power>0)rows.add(row("active.rupture",n(power),n(power*2)));potion(rows,MobEffects.SLOWNESS,0,p.duration());}
            case EXECUTION -> {if(power>0)rows.add(row("active.execution",n(power),n(power*2)));potion(rows,MobEffects.GLOWING,0,p.duration());}
            case LIFE_SIPHON -> {damage(rows,power,true);if(power>0)rows.add(row("active.lifesteal"));}
            case HUNGER_SIPHON -> {damage(rows,power*.5,false);if(power>0){rows.add(row("active.hunger",n(Math.floor(power)),n(power)));rows.add(row("active.hunger_mob"));}}
            case BOUNTY -> {damage(rows,power,false);if(power>0)rows.add(row("active.kill_xp",n(Math.floor(1+power))));}
            case GRAVITY -> {positive(rows,"active.pull",log*.2);potion(rows,MobEffects.SLOWNESS,amp,p.duration());}
            case REPULSION -> {damage(rows,power*.5,false);positive(rows,"active.push",log*.3);}
            case UPLIFT -> {positive(rows,"launch",log*.25);potion(rows,MobEffects.SLOWNESS,amp,p.duration());}
            case DOWNDRAFT -> {damage(rows,power*.5,false);positive(rows,"active.down",log*.25);}
            case DISARM -> {modifier(rows,Attributes.ATTACK_DAMAGE,-power/(10+power)*100,p.duration(),true);potion(rows,MobEffects.WEAKNESS,amp,p.duration());}
            case ARMOR_REND -> {damage(rows,power*.5,false);modifier(rows,Attributes.ARMOR,-power,p.duration(),false);}
            case MOMENTUM -> {if(power>0)rows.add(row("active.momentum",n(power)));positive(rows,"active.push",log*.1);}
            case SKY_BREAKER -> {if(power>0)rows.add(row("active.sky_breaker",n(power)));positive(rows,"active.down",log*.2);}
            case IMMOLATION -> rows.add(power>0?row("active.immolation",n(power)):row("extinguish"));
            case SHATTER -> rows.add(power>0?row("active.shatter",n(power)):row("clear_freeze"));
            case PURGE -> {damage(rows,power*.5,true);rows.add(row("active.purge"));}
            case STASIS -> {rows.add(row("stop_motion"));potion(rows,MobEffects.SLOWNESS,amp,p.duration());potion(rows,MobEffects.WEAKNESS,amp,p.duration());}
            case MEND -> {positive(rows,"heal",power);rows.add(row("active.cure"));}
            case REJUVENATE -> {positive(rows,"heal",power*.5);potion(rows,MobEffects.REGENERATION,amp,p.duration());}
            case BULWARK -> {if(power>0){rows.add(row("absorption",n(power)));rows.add(row("duration",n(p.duration()/20.0)));}potion(rows,MobEffects.RESISTANCE,amp,p.duration());}
            case HASTE -> {potion(rows,MobEffects.HASTE,amp,p.duration());potion(rows,MobEffects.SPEED,amp,p.duration());}
            case RESILIENCE -> {potion(rows,MobEffects.REGENERATION,amp,p.duration());potion(rows,MobEffects.FIRE_RESISTANCE,0,p.duration());}
            case CLEANSE -> {rows.add(row("active.cleanse"));rows.add(row("extinguish"));positive(rows,"heal",power*.25);}
            case RENEWAL -> {rows.add(row("active.renewal"));potion(rows,MobEffects.WATER_BREATHING,0,p.duration());}
            case FEATHER -> {positive(rows,"launch",log*.15);potion(rows,MobEffects.SLOW_FALLING,0,p.duration());}
            case VEIL -> {potion(rows,MobEffects.INVISIBILITY,0,p.duration());potion(rows,MobEffects.SPEED,amp,p.duration());}
            case VITALITY -> {modifier(rows,Attributes.MAX_HEALTH,power,p.duration(),false);positive(rows,"heal",power);}
            case FORTIFY -> {modifier(rows,Attributes.ARMOR,power,p.duration(),false);modifier(rows,Attributes.KNOCKBACK_RESISTANCE,power/(10+power),p.duration(),false);}
            case FURY -> {modifier(rows,Attributes.ATTACK_DAMAGE,power,p.duration(),false);modifier(rows,Attributes.ATTACK_SPEED,power*.05,p.duration(),false);}
            case REFLECT -> {rows.add(row("active.reflect",n(p.radius())));if(power>0){rows.add(row("absorption",n(power*.5)));rows.add(row("duration",n(p.duration()/20.0)));}}
            case RECALL -> {rows.add(row("active.recall"));potion(rows,MobEffects.SLOW_FALLING,0,p.duration());}
            case PHASE_STEP -> {rows.add(row("active.phase",n(p.radius())));potion(rows,MobEffects.SLOW_FALLING,0,p.duration());}
            case RESUPPLY -> {if(power>0){rows.add(row("active.repair",n(Math.ceil(power))));rows.add(row("food",n(Math.floor(power)),n(power)));rows.add(row("saturation",n(power)));positive(rows,"heal",power*.25);}}
        }
        if(rows.size()==payloadStart)rows.add(row("inactive_effect"));
        return rows;
    }
    private static void positive(List<Component> rows,String key,double value){if(value>0)rows.add(row(key,n(value)));}
    private static void damage(List<Component> rows,double value,boolean magic){positive(rows,magic?"magic_damage":"damage",value);}
    private static void potion(List<Component> rows,Holder<MobEffect> effect,double amp,int ticks){rows.add(row("potion",effect.value().getDisplayName(),n(amp+1),n(ticks/20.0)));}
    private static void modifier(List<Component> rows,Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,double amount,int ticks,boolean percent){
        if(amount==0)return;
        rows.add(row(percent?"active.mod_percent":"active.mod_flat",Component.translatable(attribute.value().getDescriptionId()),(amount>=0?"+":"")+n(amount),n(ticks/20.0)));
    }
}
