package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import static dev.govnoshevanie2.NexusAbility.*;

/** Rare utility events draw only benefits that make sense at that event. */
final class NexusContextualAbilities {
    static final Set<String> EVENTS=Set.of("item_break","unequip","tick_sleeping","tick_powder_snow",
            "sleep_start","sleep_stop","riptide_start","riptide_stop","tick_riptide","anvil","repair","smithing","enchant");
    private NexusContextualAbilities() {}
    static boolean workstation(String event){return Set.of("anvil","repair","smithing","enchant").contains(event);}
    static List<Kind> kinds(String event,ItemStack stack){
        var choices=new ArrayList<>(switch(event){
            case "tick_powder_snow"->List.of(Kind.CLEAR_FREEZE);
            case "riptide_start","tick_riptide"->List.of(Kind.AIR,Kind.SHIELD,Kind.SLOW_FALL);
            case "riptide_stop"->List.of(Kind.SLOW_FALL,Kind.AIR);
            case "item_break"->List.of(Kind.SHIELD,Kind.SPEED,Kind.MOB_EFFECT);
            case "unequip"->List.of(Kind.SLOW_FALL,Kind.SHIELD,Kind.EXTINGUISH);
            case "sleep_stop"->List.of(Kind.SPEED,Kind.SHIELD,Kind.MOB_EFFECT);
            case "tick_sleeping","sleep_start"->List.of(Kind.HEAL,Kind.FOOD,Kind.SATURATION);
            case "anvil","repair","smithing","enchant"->List.of(Kind.XP);
            default->List.<Kind>of();
        });
        if(stack.isDamageableItem()&&(workstation(event)||event.equals("tick_sleeping")||event.equals("sleep_start")))choices.add(Kind.REPAIR);
        return List.copyOf(choices);
    }
    static NexusAbility generate(String event,ItemStack stack,RandomSource random,double quality){
        var choices=new ArrayList<>(kinds(event,stack));
        java.util.Collections.rotate(choices,random.nextInt(choices.size()));
        int count=Math.min(choices.size(),random.nextInt(5)==0?2:1);
        var effects=new ArrayList<Effect>();
        double budget=NexusArtifactQuality.utilityFromQuality(Math.max(0,quality));
        for(int i=0;i<count;i++){
            Kind kind=choices.get(i);
            double power=Math.max(.1,(.5+budget/count)*(.75+NexusRarity.sample(random::nextDouble,.5,4)));
            if(!Double.isFinite(power))power=Double.MAX_VALUE;
            Identifier id=Identifier.withDefaultNamespace(kind==Kind.MOB_EFFECT?
                    event.equals("item_break")?"haste":random.nextBoolean()?"haste":"regeneration":"stone");
            if(kind==Kind.MOB_EFFECT||kind==Kind.SHIELD||kind==Kind.SPEED||kind==Kind.SLOW_FALL)power=Math.log1p(power);
            if(kind==Kind.AIR)power=Math.max(60,power*20);
            if(kind==Kind.XP||kind==Kind.REPAIR||kind==Kind.FOOD)power=Math.max(1,power);
            int duration=(int)Math.clamp(200+NexusRarity.sample(random::nextDouble,600,4),200,Integer.MAX_VALUE);
            power=Math.max(power,NexusRelicPolicy.minimumPower(new ActionSpec(kind,id,new Parameters(power,duration,0,1))));
            effects.add(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.PLAYER),
                    new ActionSpec(kind,id,new Parameters(power,duration,0,1))));
        }
        // No rare secondary state/health requirement on an already contextual event.
        int cooldown=event.equals("tick_powder_snow")?20:(int)Math.clamp(40+NexusRarity.sample(random::nextDouble,80,4),40,Integer.MAX_VALUE);
        return NexusAbilityMetrics.prepare(new NexusAbility(event,Conditions.ALWAYS,effects,cooldown),stack,false);
    }
}
