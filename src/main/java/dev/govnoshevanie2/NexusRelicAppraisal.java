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
            // Native DAMAGE_ITEM stops at maxDamage-1; it cannot permanently cancel
            // the price of renewable health, defenses or execution after saturation.
            if(action.kind()==Kind.DAMAGE_ITEM)continue;
            safe.add(effect);
            boolean self=effect.target().mode()==Target.SELF||effect.target().mode()==Target.OWNER;
            if(self&&action.kind()==Kind.HEAL)peaks.merge("healing",healingQuality(p.power(),period),Double::sum);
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
            if(action.kind()==Kind.SET_HEALTH){
                double execution=NexusAbilityMetrics.executionQuality(effect)*Math.min(1,20/period);
                peaks.merge("execution",finite(execution),Math::max);
            }
            if(self&&(action.kind()==Kind.SHIELD||action.kind()==Kind.MOB_EFFECT&&action.registryId().getPath().equals("resistance")))
                peaks.merge("resistance",resistanceQuality(p.power(),NexusAbilityMetrics.uptime(ability,p.duration())),Math::max);
            if(self&&action.kind()==Kind.MOB_EFFECT&&action.registryId().getPath().equals("health_boost"))
                peaks.merge("health_capacity",(1+Math.floor(Math.min(Integer.MAX_VALUE,p.power())))*NexusAbilityMetrics.uptime(ability,p.duration()),Math::max);
            if(self&&action.kind()==Kind.MOB_EFFECT&&action.registryId().getPath().equals("regeneration"))
                peaks.merge("regeneration",regenerationQuality(p.power(),NexusAbilityMetrics.uptime(ability,p.duration())),Math::max);
            if(action.kind()==Kind.MOB_EFFECT){
                double hostile=NexusAbilityMetrics.hostilePotionQuality(effect);
                double duty=action.registryId().getPath().equals("levitation")?NexusAbilityMetrics.uptime(ability,p.duration()):Math.max(NexusAbilityMetrics.uptime(ability,p.duration()),Math.min(1,20/period));
                if(hostile>0)peaks.merge("hostile_potion/"+action.registryId(),finite(hostile*duty),Math::max);
            }
            double directDamage=NexusAbilityMetrics.directDamageQuality(effect);
            if(directDamage>0)peaks.merge("direct_damage/"+action.kind(),finite(directDamage*Math.min(1,20/period)),Double::sum);
            if(action.kind()==Kind.ACTIVE_ACTION) {
                var definition=NexusActiveActionCatalog.find(action.registryId());if(definition==null)continue;
                double duty=NexusAbilityMetrics.uptime(ability,p.duration());
                peaks.merge("active_attributes/"+definition.payload(),finite(NexusAbilityMetrics.activeAttributeQuality(definition,p)*duty),Math::max);
                double heal=switch(definition.payload()){
                    case MEND,VITALITY->p.power();case REJUVENATE,LIFE_SIPHON->p.power()*.5;
                    case CLEANSE,RESUPPLY->p.power()*.25;default->0;
                };
                if(heal>0)peaks.merge("healing",healingQuality(heal*p.count(),period),Double::sum);
                if(definition.payload()==NexusActiveActionCatalog.Payload.REJUVENATE||definition.payload()==NexusActiveActionCatalog.Payload.RESILIENCE)
                    peaks.merge("regeneration",regenerationQuality(Math.floor(Math.log1p(p.power())/Math.log(2)),duty),Math::max);
                if(definition.payload()==NexusActiveActionCatalog.Payload.BULWARK){
                    peaks.merge("absorption",finite(p.power()*duty),Math::max);
                    peaks.merge("resistance",resistanceQuality(Math.floor(Math.log1p(p.power())/Math.log(2)),duty),Math::max);
                }
                if(definition.payload()==NexusActiveActionCatalog.Payload.VITALITY)
                    peaks.merge("vitality/"+definition.id(),finite(p.power()*duty),Math::max);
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
        var attributes=safe.stream().filter(e->e.action().kind()==Kind.ATTRIBUTE||e.action().kind()==Kind.ATTR_ADD||e.action().kind()==Kind.ATTR_MULTIPLY_TOTAL).toList();
        if(!attributes.isEmpty())peaks.put("temporary_attributes",NexusAbilityMetrics.practicalTimedAttributes(
                new NexusAbility(ability.trigger(),ability.conditions(),attributes,ability.cooldownTicks()),stack));
        double signed=safe.isEmpty()?0:NexusAbilityMetrics.signedUtility(
                new NexusAbility(ability.trigger(),ability.conditions(),safe,ability.cooldownTicks()),stack);
        double ordinary=Math.max(0,signed);
        double peak=0;for(double value:peaks.values())peak=finite(peak+value);
        double negativePenalty=signed<0?Math.sqrt(-signed):0;
        double result=finite(Math.max(base,finite(nativeOffense))+Math.max(NexusArtifactQuality.qualityFromUtility(finite(ordinary)),peak))/(1+risk+negativePenalty);
        return risk>0?Math.max(.1,result):result;
    }
    public record Calibration(double scale,double floorQuality) {}
    /** Calibrate complete creation snapshots in log space, including extremely large rolled powers. */
    static Calibration calibrate(ItemStack stack,double target,java.util.function.ToDoubleFunction<ItemStack> appraise,
            java.util.function.DoubleConsumer applyScale){
        applyScale.accept(0);double floor=appraise.applyAsDouble(stack);
        if(floor>target)return new Calibration(0,floor);
        applyScale.accept(1);
        if(appraise.applyAsDouble(stack)<=target)return new Calibration(1,floor);
        double low=-1074,high=0;
        for(int i=0;i<24;i++){
            double middle=(low+high)*.5;applyScale.accept(Math.pow(2,middle));
            if(appraise.applyAsDouble(stack)<=target)low=middle;else high=middle;
        }
        double scale=Math.pow(2,low);applyScale.accept(scale);
        return new Calibration(scale,floor);
    }
    /** Restored HP during a five-second reference encounter, including failed proc attempts. */
    static double healingQuality(double hp,double periodTicks){return finite(Math.min(Float.MAX_VALUE,Math.max(0,hp))*100/Math.max(1,periodTicks));}
    static double regenerationQuality(double amplifier,double coverage){
        return finite(Math.max(0,NexusAbilityMetrics.potion(net.minecraft.resources.Identifier.withDefaultNamespace("regeneration"),amplifier))*20*Math.clamp(coverage,0,1));
    }
    /** Ordinary-damage effective HP; full renewable immunity has the execution-scale premium. */
    static double resistanceQuality(double amplifier,double coverage){
        double reduction=Math.min(1,.2*(1+Math.floor(Math.min(Integer.MAX_VALUE,Math.max(0,amplifier)))));
        double residual=1-reduction*Math.clamp(coverage,0,1);
        return residual<=0?10000:Math.min(10000,Math.max(0,20/residual-20));
    }
    /** One quality point per renewable protected HP; short/infrequent protection has lower coverage. */
    static double absorptionQuality(double hp,double durationTicks,double periodTicks){
        return finite(hp*Math.min(1,Math.max(0,durationTicks)/Math.max(1,periodTicks)));
    }
    static double programDefense(NexusEnchantmentEffect program,int level,double strength,double periodTicks){
        if(program==null||program.chance()<=0)return 0;
        double result=0,healing=0;
        for(var operation:program.operations()){
            double power=Math.min(Float.MAX_VALUE,operation.power()*(1+.1*Math.max(0,level-1))*strength);
            if(operation.kind().equals("totem")){
                double hp=4*(1+Math.min(Integer.MAX_VALUE,Math.floor(power/8)));
                result=Math.max(result,absorptionQuality(hp,Math.min(Integer.MAX_VALUE,operation.duration()*strength),periodTicks/program.chance()));
            }
            if(operation.kind().equals("heal")||operation.kind().equals("second_wind"))healing=finite(healing+power);
            if(operation.kind().equals("self_buff")||operation.kind().equals("march"))
                result=Math.max(result,.13*(1+Math.floor(power/8))*Math.min(1,operation.duration()*strength*program.chance()/Math.max(1,periodTicks)));
        }
        return Math.max(result,healingQuality(healing,periodTicks/program.chance()));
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
            double power;
            if(a.kind()==Kind.SET_HEALTH&&benefit&&NexusAbilityMetrics.executionQuality(effect)>0)
                power=scale<=0?Float.MAX_VALUE:Math.min(Float.MAX_VALUE,(1+p.power())/scale-1);
            else power=a.kind()==Kind.LIGHTNING||!benefit?p.power():Math.max(minimum,p.power()*scale);
            effects.add(new Effect(effect.position(),effect.target(),new ActionSpec(a.kind(),a.registryId(),
                    new Parameters(power,p.duration(),p.radius(),p.count()))));
        }
        return new NexusAbility(ability.trigger(),ability.conditions(),effects,ability.cooldownTicks());
    }
    static NexusAbility scaledForBudget(NexusAbility ability,double scale,ItemStack stack){
        var powers=scaled(ability,scale,stack);var effects=new ArrayList<Effect>();
        for(int i=0;i<ability.effects().size();i++){
            var before=ability.effects().get(i);var effect=powers.effects().get(i);var a=effect.action();var p=a.parameters();
            boolean benefit=NexusAbilityMetrics.signedUtility(new NexusAbility(ability.trigger(),ability.conditions(),List.of(before),ability.cooldownTicks()),stack)>0;
            if(!benefit){effects.add(before);continue;}
            var original=before.action().parameters();
            double power=p.power();
            if(original.power()<0&&a.kind()!=Kind.SET_HEALTH)power=original.power()*scale;
            int minimumDuration=NexusRelicPolicy.timedBenefit(a)?Math.min(200,original.duration()):1;
            int duration=(int)Math.max(minimumDuration,Math.min(Integer.MAX_VALUE,minimumDuration+(original.duration()-minimumDuration)*scale));
            double minimumRadius=a.kind()==Kind.ACTIVE_ACTION?Math.min(6,original.radius()):Math.min(1,original.radius());
            double radius=minimumRadius+(original.radius()-minimumRadius)*scale;
            int count=(int)Math.max(1,Math.min(Integer.MAX_VALUE,1+(original.count()-1d)*scale));
            effects.add(new Effect(effect.position(),effect.target(),new ActionSpec(a.kind(),a.registryId(),new Parameters(power,duration,radius,count))));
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
