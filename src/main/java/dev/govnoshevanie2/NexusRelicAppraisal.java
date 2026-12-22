package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.world.item.ItemStack;
import static dev.govnoshevanie2.NexusAbility.*;

/** Practical display appraisal, separate from the historical rarity/budget conversion. */
public final class NexusRelicAppraisal {
    private NexusRelicAppraisal() {}
    public static double quality(ItemStack stack,double otherUtility) {
        return quality(stack,otherUtility,0);
    }
    static double quality(ItemStack stack,double otherUtility,double nativeOffense) {
        nativeOffense=Math.max(nativeOffense,NexusItemComponentGenerator.practicalQuality(stack));
        double base=NexusArtifactQuality.qualityFromUtility(finite(otherUtility));
        var ability=stack.get(Content.NEXUS_ABILITY);
        if(ability==null||!NexusAbilityTriggers.compatible(ability.trigger(),stack))return Math.max(base,finite(nativeOffense));
        double chance=ability.conditions().chance()*NexusAbilityMetrics.availability(ability);
        if(chance<=0)return Math.max(base,finite(nativeOffense));
        double opportunity=opportunity(ability.trigger());
        double period=opportunity*(Math.max(0,Math.ceil(ability.cooldownTicks()/opportunity)-1)+1/chance);
        var safe=new ArrayList<Effect>();var peaks=new HashMap<String,Double>();double risk=0;
        for(var effect:ability.effects()) {
            if(!effect.compatible())continue;
            var action=effect.action();var p=action.parameters();
            // Saved programs can contain hazards forbidden by today's generation policy.
            // Their native execution remains dangerous, so do not discard the downside.
            if(nearSelfLightning(effect)) {risk+=10*chance;continue;}
            if(!NexusAbilityMetrics.possible(effect,ability.trigger(),stack))continue;
            safe.add(effect);
            boolean self=effect.target().mode()==Target.SELF||effect.target().mode()==Target.OWNER;
            if(self){
                double hearts=action.kind()==Kind.ABSORPTION?p.power():
                        action.kind()==Kind.TOTEM||action.kind()==Kind.MOB_EFFECT&&action.registryId().getPath().equals("absorption")
                                ?4*(1+Math.min(Integer.MAX_VALUE,Math.floor(p.power()))):0;
                if(hearts>0)peaks.merge("absorption",absorptionQuality(hearts,p.duration(),period),Math::max);
            }
            if(self&&(action.kind()==Kind.SPEED||action.kind()==Kind.MOB_EFFECT&&action.registryId().getPath().equals("speed"))) {
                double level=1+Math.min(Integer.MAX_VALUE,Math.floor(p.power()));
                peaks.merge("speed",finite(.13*level*Math.min(1,p.duration()/period)),Math::max);
            }
            if(action.kind()==Kind.ACTIVE_ACTION) {
                var definition=NexusActiveActionCatalog.find(action.registryId());if(definition==null)continue;
                double damage=switch(definition.payload()) {
                    case IMPACT,ARCANE,EMBER,THUNDER,LIFE_SIPHON,EXECUTION,RUPTURE,IMMOLATION,SHATTER->p.power();
                    case FROST,ARMOR_REND->p.power()*.5;case VENOM->p.power()*.4;default->0;
                };
                double healing=definition.payload()==NexusActiveActionCatalog.Payload.LIFE_SIPHON?.5:0;
                double delivery=definition.delivery()==NexusActiveActionCatalog.Delivery.RUNE?Math.min(1,p.duration()/40.0):1;
                // Preserve potential burst/lethality; never clamp it to a twenty-health dummy.
                double burst=finite(damage*p.count()*(1+healing)/5*delivery*Math.min(1,20/period));
                peaks.merge("burst/"+action.registryId(),burst,Double::sum);
            }
        }
        double signed=safe.isEmpty()?0:NexusAbilityMetrics.signedUtility(
                new NexusAbility(ability.trigger(),ability.conditions(),safe,ability.cooldownTicks()),stack);
        double ordinary=Math.max(0,signed);
        double peak=0;for(double value:peaks.values())peak=finite(peak+value);
        double negativePenalty=signed<0?Math.sqrt(-signed):0;
        double result=Math.max(finite(nativeOffense),finite(base+Math.max(NexusArtifactQuality.qualityFromUtility(finite(ordinary)),peak)))/(1+risk+negativePenalty);
        return risk>0?Math.max(.1,result):result;
    }
    public record Calibration(double scale,double floorQuality) {}
    /** One quality point per renewable protected HP; short/infrequent protection has lower coverage. */
    static double absorptionQuality(double hp,double durationTicks,double periodTicks){
        return finite(hp*Math.min(1,Math.max(0,durationTicks)/Math.max(1,periodTicks)));
    }
    static double programDefense(NexusEnchantmentEffect program,int level,double strength,double periodTicks){
        if(program==null||program.chance()<=0)return 0;
        double result=0;
        for(var operation:program.operations())if(operation.kind().equals("totem")){
            double power=Math.min(Float.MAX_VALUE,operation.power()*(1+.1*Math.max(0,level-1))*strength);
            double hp=4*(1+Math.min(Integer.MAX_VALUE,Math.floor(power/8)));
            result=Math.max(result,absorptionQuality(hp,Math.min(Integer.MAX_VALUE,operation.duration()*strength),periodTicks/program.chance()));
        }
        return result;
    }
    /** Bounded parameter calibration: no reroll, new RNG draw or trigger/condition rewriting. */
    public static Calibration calibrate(ItemStack stack,double target,double otherUtility) {
        var original=stack.get(Content.NEXUS_ABILITY);
        if(original==null||quality(stack,otherUtility)<=target)return new Calibration(1,0);
        stack.set(Content.NEXUS_ABILITY,scaled(original,0,stack));
        double floor=quality(stack,otherUtility);
        if(floor>=target)return new Calibration(0,floor);
        double low=0,high=1;
        for(int i=0;i<24;i++) {
            double middle=(low+high)*.5;stack.set(Content.NEXUS_ABILITY,scaled(original,middle,stack));
            if(quality(stack,otherUtility)<=target)low=middle;else high=middle;
        }
        stack.set(Content.NEXUS_ABILITY,scaled(original,low,stack));
        return new Calibration(low,floor);
    }
    private static NexusAbility scaled(NexusAbility ability,double scale,ItemStack stack) {
        var effects=new ArrayList<Effect>();
        for(var effect:ability.effects()) {
            var a=effect.action();var p=a.parameters();
            double minimum=NexusRelicPolicy.minimumPower(a);
            // A hazardous lightning strike has native damage, independent of the stored power.
            boolean benefit=NexusAbilityMetrics.signedUtility(new NexusAbility(ability.trigger(),ability.conditions(),List.of(effect),ability.cooldownTicks()),stack)>0;
            double power=a.kind()==Kind.LIGHTNING||!benefit?p.power():Math.max(minimum,p.power()*scale);
            effects.add(new Effect(effect.position(),effect.target(),new ActionSpec(a.kind(),a.registryId(),
                    new Parameters(power,p.duration(),p.radius(),p.count()))));
        }
        return new NexusAbility(ability.trigger(),ability.conditions(),effects,ability.cooldownTicks());
    }
    private static boolean nearSelfLightning(Effect e) {
        if(e.action().kind()!=Kind.LIGHTNING)return false;
        var p=e.position();return switch(p.mode()) {
            case SELF_FEET,SELF_EYE,HIT_POINT,TARGET->true;
            case ABOVE,BELOW,AIM,RANDOM_RING->p.range()+Math.abs(p.x())+Math.abs(p.y())+Math.abs(p.z())<4;
            default->false;
        };
    }
    private static double opportunity(String event) {
        if(Set.of("login","respawn","death").contains(event))return 24000;
        if(Set.of("dimension_change","totem_save").contains(event))return 2400;
        if(event.startsWith("hurt")||event.equals("shield_block"))return 40;
        if(event.startsWith("kill_entity")||Set.of("consume","eat","drink").contains(event))return 100;
        if(Set.of("craft","smelt","anvil","repair","enchant","smithing").contains(event))return 400;
        return 20;
    }
    private static double finite(double n) {return Double.isNaN(n)?0:Math.clamp(n,0,Double.MAX_VALUE);}
}
