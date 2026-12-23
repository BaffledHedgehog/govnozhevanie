package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import static dev.govnoshevanie2.NexusAbility.*;

/** Reference-scenario utility, not the sampled rarity budget. See docs/nexus-utility-metrics.md. */
final class NexusAbilityMetrics {
    private static final float[] ARMOR_REFERENCE_HITS={8,40,1000,1_000_000};
    private NexusAbilityMetrics() {}
    private record Scope(TargetSpec target, PositionSpec position) {}
    private record State(Scope scope, String channel) {}
    private record AttributeGroup(Scope scope,Identifier attribute) {}
    private record TimedAttribute(ActionSpec action,double uptime) {}

    static double attributeBase(Identifier id){
        return switch(id.getPath()){
            case "max_health"->20;case "attack_damage"->8;case "attack_speed"->4;
            case "movement_speed"->.1;case "flying_speed"->.4;case "jump_strength"->.42;
            case "gravity"->.08;case "block_interaction_range"->4.5;case "entity_interaction_range"->3;
            case "armor"->15;case "armor_toughness"->4;
            case "artifact_bow_power"->0;
            case "submerged_mining_speed"->.2;case "sneaking_speed"->.3;
            case "oxygen_bonus","mining_efficiency","luck","knockback_resistance","max_absorption","water_movement_efficiency","movement_efficiency","sweeping_damage_ratio","explosion_knockback_resistance"->0;
            default->1;
        };
    }
    static double practicalAttributeBase(Identifier id){return switch(id.getPath()){
        case "attack_knockback"->0;case "step_height"->.6;case "safe_fall_distance"->3;default->attributeBase(id);
    };}

    /** Practical native strength; kept separate from historical generation-budget units. */
    static double practicalAttribute(Identifier id,double base,double after){
        String key=id.getPath();double delta=after-base;
        double result=switch(key){
            case "attack_damage"->delta;
            case "armor"->armorQuality(after,4)-armorQuality(base,4);
            case "armor_toughness"->armorQuality(15,after)-armorQuality(15,base);
            case "max_health","max_absorption"->delta/4;
            case "attack_speed"->delta/.4;case "attack_knockback"->delta/.5;
            case "movement_speed","flying_speed"->delta/.02;
            case "jump_strength","artifact_bow_power"->delta/.1;
            // Native air use has probability 1/(1+oxygen_bonus). Longer dives
            // are utility, not linear protected HP or attack damage; retain
            // an unbounded rating with diminishing value for additional time.
            case "oxygen_bonus"->NexusArtifactQuality.qualityFromUtility(Math.max(0,after))
                    -NexusArtifactQuality.qualityFromUtility(Math.max(0,base));
            case "knockback_resistance","explosion_knockback_resistance"->(Math.clamp(after,0,1)-Math.clamp(base,0,1))*2;
            case "water_movement_efficiency","movement_efficiency","sweeping_damage_ratio","submerged_mining_speed","sneaking_speed"->(Math.clamp(after,0,1)-Math.clamp(base,0,1))/.2;
            case "fall_damage_multiplier","burning_time"->(Math.max(0,base)-Math.max(0,after))*2;
            case "gravity","scale","camera_distance","waypoint_transmit_range","waypoint_receive_range"->0;
            default->delta;
        };
        return finite(result);
    }
    /** Native modifier payloads use fixed IDs: repeated pulses refresh, never stack. */
    static double activeAttributeQuality(NexusActiveActionCatalog.Definition definition,Parameters parameters){
        var amounts=new HashMap<Identifier,double[]>();double power=Math.min(Float.MAX_VALUE,parameters.power());
        int amplifier=(int)Math.min(Integer.MAX_VALUE,Math.floor(Math.log1p(parameters.power())/Math.log(2)));
        var effects=switch(definition.payload()){
            case THUNDER,WITHER,DISARM->List.of(net.minecraft.world.effect.MobEffects.WEAKNESS);
            case FROST,GRAVITY,UPLIFT,RUPTURE->List.of(net.minecraft.world.effect.MobEffects.SLOWNESS);
            case STASIS->List.of(net.minecraft.world.effect.MobEffects.SLOWNESS,net.minecraft.world.effect.MobEffects.WEAKNESS);
            case HASTE->List.of(net.minecraft.world.effect.MobEffects.HASTE,net.minecraft.world.effect.MobEffects.SPEED);
            case VEIL->List.of(net.minecraft.world.effect.MobEffects.SPEED);
            default->List.<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>>of();
        };
        for(var effect:effects)effect.value().createModifiers(definition.payload()==NexusActiveActionCatalog.Payload.RUPTURE?0:amplifier,
                (attribute,modifier)->combineAttribute(amounts,attribute.unwrapKey().orElseThrow().identifier(),modifier.amount(),modifier.operation()));
        switch(definition.payload()){
            case FURY->{combineAttribute(amounts,Identifier.withDefaultNamespace("attack_damage"),power,AttributeModifier.Operation.ADD_VALUE);
                combineAttribute(amounts,Identifier.withDefaultNamespace("attack_speed"),power*.05,AttributeModifier.Operation.ADD_VALUE);}
            case FORTIFY->{combineAttribute(amounts,Identifier.withDefaultNamespace("armor"),power,AttributeModifier.Operation.ADD_VALUE);
                combineAttribute(amounts,Identifier.withDefaultNamespace("knockback_resistance"),power/(10+power),AttributeModifier.Operation.ADD_VALUE);}
            case DISARM->combineAttribute(amounts,Identifier.withDefaultNamespace("attack_damage"),-power/(10+power),AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            case ARMOR_REND->combineAttribute(amounts,Identifier.withDefaultNamespace("armor"),-power,AttributeModifier.Operation.ADD_VALUE);
            // VITALITY's existing protected-HP floor is stronger than max_health/4.
            default->{}
        }
        double result=0;
        for(var entry:amounts.entrySet()){
            double base=practicalAttributeBase(entry.getKey());var parts=entry.getValue();
            double after=Math.max(0,finite((base+parts[0])*(1+parts[1])*parts[2]));
            result=finite(result+practicalAttribute(entry.getKey(),base,after));
        }
        return Math.max(0,definition.beneficial()?result:-result);
    }
    private static void combineAttribute(Map<Identifier,double[]> amounts,Identifier id,double amount,AttributeModifier.Operation operation){
        var parts=amounts.computeIfAbsent(id,ignored->new double[]{0,0,1});
        switch(operation){case ADD_VALUE->parts[0]+=amount;case ADD_MULTIPLIED_BASE->parts[1]+=amount;case ADD_MULTIPLIED_TOTAL->parts[2]*=1+amount;}
    }
    /** Mirrors native CombatRules, including clamp(min>max) after procedural range lifting. */
    private static double armorQuality(double armor,double toughness){
        // LivingEntity#getArmorValue is an int. Keep fractional appraisal smooth,
        // but respect its representable ceiling rather than probing impossible armor.
        float a=(float)Math.min(Integer.MAX_VALUE,Math.max(0,armor));
        float t=(float)Math.min(Float.MAX_VALUE,Math.max(0,toughness));double result=0;
        for(int i=0;i<=ARMOR_REFERENCE_HITS.length;i++){
            // A fixed largest hit misses the clamp's lower-bound branch once armor
            // grows past that reference. Include one native-representable scaled hit.
            float hit=i<ARMOR_REFERENCE_HITS.length?ARMOR_REFERENCE_HITS[i]
                    :(float)Math.min(Float.MAX_VALUE,(double)a*(2+t/4.0)*1.6);
            float reduction=net.minecraft.util.Mth.clamp(a-hit/(2+t/4),a*.2f,20)/25;
            double residual=1-reduction;
            double value=residual<=0?10000:Math.min(10000,Math.max(0,20/residual-20));
            result=Math.max(result,value);
        }
        return result;
    }
    static double attribute(Identifier id,double amount,AttributeModifier.Operation operation) {
        String key=id.getPath();double base=attributeBase(id);
        double delta=operation==AttributeModifier.Operation.ADD_VALUE?amount:base*amount;
        double unit=switch(key){
            case "max_health","attack_damage","max_absorption"->4;
            case "attack_speed"->.4;case "movement_speed","flying_speed"->.02;
            case "artifact_bow_power"->.1;
            case "jump_strength"->.1;case "armor"->3;case "armor_toughness"->2;
            case "knockback_resistance","explosion_knockback_resistance","water_movement_efficiency","movement_efficiency","sweeping_damage_ratio","sneaking_speed","submerged_mining_speed"->.2;
            case "block_interaction_range","entity_interaction_range","oxygen_bonus","mining_efficiency","mining_speed","block_break_speed","luck","safe_fall_distance","step_height"->1;
            case "fall_damage_multiplier","burning_time"->-1;
            // Size, camera, tracking and gravity have no consistently beneficial direction.
            default->0;
        };
        if(unit==0)return 0;
        if(key.endsWith("knockback_resistance")||Set.of("water_movement_efficiency","movement_efficiency","sweeping_damage_ratio","submerged_mining_speed","sneaking_speed").contains(key))
            delta=Math.clamp(base+delta,0,1)-base;
        if(key.equals("armor"))delta=Math.clamp(base+delta,0,30)-base;
        if(unit<0)delta=Math.max(0,base+delta)-base;
        return finite(delta/unit);
    }

    /** Signed benefit to a normal living recipient, at full uptime. Amplifier is zero based. */
    static double potion(Identifier id,double amplifier) {
        int amp=(int)Math.floor(Math.min(Integer.MAX_VALUE,Math.max(0,amplifier)));
        double level=1.0+amp,periodicPower=amp>255?Math.min(Float.MAX_VALUE,Math.scalb(1.0,amp-255)):1;
        return switch(id.getPath()) {
            case "speed","haste","strength","health_boost","absorption","jump_boost","luck"->level;
            case "regeneration"->20.0/Math.max(1,50/Math.pow(2,Math.min(31,amp)))*periodicPower/4;
            case "poison"->-20.0/Math.max(1,25/Math.pow(2,Math.min(31,amp)))*periodicPower/4;
            case "wither"->-20.0/Math.max(1,40/Math.pow(2,Math.min(31,amp)))*periodicPower/4;
            case "instant_health"->Math.min(Float.MAX_VALUE,Math.scalb(4.0,amp))/4;
            case "instant_damage"->-Math.min(Float.MAX_VALUE,Math.scalb(6.0,amp))/4;
            case "resistance"->NexusRelicAppraisal.resistanceQuality(amp,1);
            case "fire_resistance"->1.5;case "water_breathing","slow_falling","night_vision","invisibility","conduit_power","dolphins_grace"->.75;
            case "saturation"->Math.min(20,level)/4;
            case "slowness"->-Math.min(1,.15*level)*4;
            case "mining_fatigue"->-(1-Math.pow(.3,level))*3;
            case "weakness"->-level;case "hunger"->-.5*level;
            case "levitation"->-level;
            case "blindness","darkness","nausea","unluck"->-1;
            // Cosmetic/encounter-creating statuses are not a free power bonus.
            case "glowing","bad_omen","raid_omen","trial_omen","hero_of_the_village","infested","oozing","weaving","wind_charged"->0;
            default->0;
        };
    }

    static double utility(NexusAbility ability,ItemStack stack) {
        return Math.max(0,signedUtility(ability,stack));
    }
    static double signedUtility(NexusAbility ability,ItemStack stack) {
        if(ability==null||!stack.isEmpty()&&!NexusAbilityTriggers.compatible(ability.trigger(),stack))return 0;
        double availability=availability(ability);
        if(availability<=0)return 0;
        double chance=ability.conditions().chance()*availability;
        if(chance<=0)return 0;
        // A failed attempt does not start cooldown. Expected wait includes retries.
        double opportunity=eventTicks(ability.trigger());
        double dead=Math.max(0,Math.ceil(ability.cooldownTicks()/opportunity)-1);
        double activations=200/(opportunity*(dead+1/chance));
        var states=new HashMap<State,Double>();
        var attributes=new HashMap<AttributeGroup,Map<ActionSpec,TimedAttribute>>();
        double instant=0,durabilityRoom=stack.isDamageableItem()?Math.max(0,stack.getMaxDamage()-1-stack.getDamageValue()):0;
        for(var effect:ability.effects()){
            if(!effect.compatible()||!possible(effect,ability.trigger(),stack))continue;
            var a=effect.action();var p=a.parameters();var scope=scope(effect);
            // These operations always act on the carried item, irrespective of the selected entity.
            if(a.kind()==Kind.REPAIR){instant=finite(instant+Math.min(stack.getMaxDamage(),p.power())/20*activations);continue;}
            if(a.kind()==Kind.DAMAGE_ITEM){double spent=Math.min(durabilityRoom,p.power());durabilityRoom-=spent;instant=finite(instant-spent/20);continue;}
            if(a.kind()==Kind.ATTRIBUTE||a.kind()==Kind.ATTR_ADD||a.kind()==Kind.ATTR_MULTIPLY_TOTAL){
                double duty=uptime(p.duration(),opportunity,dead,chance);
                attributes.computeIfAbsent(new AttributeGroup(scope,a.registryId()),ignored->new HashMap<>()).putIfAbsent(a,new TimedAttribute(a,duty));
                continue;
            }
            String channel=channel(a);
            var key=new State(scope,channel);
            if(a.kind()==Kind.CLEAR_ALL_EFFECTS){
                boolean removed=states.keySet().removeIf(k->k.scope.equals(scope)&&k.channel.startsWith("potion/"));
                if(!removed)instant+=.25*recipient(effect,false)*activations;
                continue;
            }
            if(a.kind()==Kind.CLEAR_EFFECT){
                if(states.remove(new State(scope,"potion/"+a.registryId()))==null)
                    instant+=-potion(a.registryId(),0)*recipient(effect,true)*.25*activations;
                continue;
            }
            if(a.kind()==Kind.EXTINGUISH){
                if(states.remove(new State(scope,"fire"))==null)instant+=.5*recipient(effect,true)*activations;
                continue;
            }
            if(a.kind()==Kind.STOP_MOTION||a.kind()==Kind.INVERT_MOTION||a.kind()==Kind.VELOCITY_LOOK){
                states.remove(new State(scope,"motion"));
            }
            double value=perActivation(effect,stack,ability.trigger());
            double targets=targets(effect);
            double duty=uptime(p.duration(),opportunity,dead,chance);
            double score=value*recipient(effect,beneficial(a))*targets*(timed(a.kind())?duty:activations);
            score=finite(score);
            if(channel.isEmpty())instant=finite(instant+score);
            else if(channel.equals("absorption")||channel.equals("health")||channel.equals("motion"))states.put(key,score);
            else states.merge(key,score,(old,next)->Math.abs(next)>Math.abs(old)?next:old);
        }
        for(double value:states.values())instant=finite(instant+value);
        for(var group:attributes.entrySet())instant=finite(instant+attributeCombination(group.getKey(),group.getValue().values(),false));
        return finite(instant);
    }

    /** Stationary renewal coverage E[min(interarrival, duration)] / E[interarrival]. */
    private static double uptime(int duration,double opportunity,double dead,double chance){
        double window=duration/opportunity;
        if(window<=dead)return window/(dead+1/chance);
        double tail=window-dead,whole=Math.floor(tail),fraction=tail-whole;
        double logMiss=Math.log1p(-chance);
        double missed=whole==0?1:Math.exp(whole*logMiss);
        double expected=whole==0?0:-Math.expm1(whole*logMiss)/chance;
        return Math.clamp((dead+expected+fraction*missed)/(dead+1/chance),0,1);
    }
    static double uptime(NexusAbility ability,int duration){
        double chance=ability.conditions().chance()*availability(ability);if(chance<=0)return 0;
        double opportunity=eventTicks(ability.trigger());
        return uptime(duration,opportunity,Math.max(0,Math.ceil(ability.cooldownTicks()/opportunity)-1),chance);
    }

    static double practicalTimedAttributes(NexusAbility ability,ItemStack stack){
        var attributes=new HashMap<AttributeGroup,Map<ActionSpec,TimedAttribute>>();
        for(var effect:ability.effects()){
            var action=effect.action();
            if(!(action.kind()==Kind.ATTRIBUTE||action.kind()==Kind.ATTR_ADD||action.kind()==Kind.ATTR_MULTIPLY_TOTAL)
                    ||!effect.compatible()||!possible(effect,ability.trigger(),stack))continue;
            attributes.computeIfAbsent(new AttributeGroup(scope(effect),action.registryId()),ignored->new HashMap<>())
                    .putIfAbsent(action,new TimedAttribute(action,uptime(ability,action.parameters().duration())));
        }
        double result=0;
        for(var group:attributes.entrySet())result=finite(result+attributeCombination(group.getKey(),group.getValue().values(),true));
        return Math.max(0,result);
    }
    private static double attributeCombination(AttributeGroup group,Collection<TimedAttribute> modifiers,boolean practical){
        var ordered=new ArrayList<>(modifiers);ordered.sort(Comparator.comparingDouble(TimedAttribute::uptime));
        double add=0,multiplyBase=0,logTotal=0;
        for(var modifier:ordered){double amount=modifier.action().parameters().power();switch(modifier.action().kind()){
            case ATTR_ADD->add=finite(add+amount);
            case ATTRIBUTE->multiplyBase=finite(multiplyBase+amount);
            case ATTR_MULTIPLY_TOTAL->logTotal+=Math.log1p(amount);
            default->{}
        }}
        double base=practical?practicalAttributeBase(group.attribute()):attributeBase(group.attribute()),previous=0,result=0;
        for(var modifier:ordered){
            double width=modifier.uptime()-previous;
            if(width>0){
                double after=finite((base+add)*(1+multiplyBase)*Math.exp(Math.min(Math.log(Double.MAX_VALUE),logTotal)));
                double value=practical?practicalAttribute(group.attribute(),base,after):attribute(group.attribute(),after-base,AttributeModifier.Operation.ADD_VALUE);
                var target=group.scope().target();var synthetic=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,0),target,modifier.action());
                result=finite(result+value*width*recipient(synthetic,true));previous=modifier.uptime();
            }
            double amount=modifier.action().parameters().power();switch(modifier.action().kind()){
                case ATTR_ADD->add=Math.max(0,add-amount);
                case ATTRIBUTE->multiplyBase=Math.max(0,multiplyBase-amount);
                case ATTR_MULTIPLY_TOTAL->logTotal=Math.max(0,logTotal-Math.log1p(amount));
                default->{}
            }
        }
        return result;
    }

    private static double perActivation(Effect e,ItemStack stack,String trigger) {
        var a=e.action();var p=a.parameters();
        double power=switch(a.kind()){
            case HEAL,DAMAGE,MAGIC_DAMAGE,SET_HEALTH,ABSORPTION,FOOD,SATURATION,EXHAUSTION,FEED_FULL,PUSH,PULL,LAUNCH,DASH,VORTEX,PROJECTILE->Math.min(Float.MAX_VALUE,p.power());
            default->p.power();
        };
        return switch(a.kind()) {
            case ACTIVE_ACTION->NexusActiveActions.utility(a);
            case SMELT_OUTPUT->power*4;
            case SMELT_EXPERIENCE,SMELT_SPEED->power*2;
            case SOUND,PARTICLES,LOOK->0;
            case HEAL->trigger.equals("tick_full_health")&&e.target().mode()==Target.SELF?0:Math.min(20,power)/4;
            case DAMAGE,MAGIC_DAMAGE->power/4;
            case SET_HEALTH->e.target().mode()==Target.SELF||e.target().mode()==Target.OWNER
                    ?power==0?-10000:(Math.min(20,power)-10)/4:-executionPower(power);
            case ABSORPTION->power/4;
            case MOB_EFFECT->potionFor(e,a.registryId(),power);
            case SLOW_FALL->potion(Identifier.withDefaultNamespace("slow_falling"),power);
            case SHIELD->potion(Identifier.withDefaultNamespace("resistance"),power);
            case TOTEM->potion(Identifier.withDefaultNamespace("absorption"),power);
            case GLOW->.1;case BLIND->1;case WEAKEN->power+1;case SPEED->power+1;
            case FIRE->1;case FREEZE->p.duration()>140?.5:0;
            case CLEAR_FREEZE->.5;
            case EXTINGUISH,CLEAR_ALL_EFFECTS,CLEAR_EFFECT->0;
            case REMOVE_FIRE_RESISTANCE->.5;
            case AIR->Math.min(300,power)/60;
            case FOOD,SATURATION->Math.min(20,power)/4;
            case FEED_FULL->5+Math.min(20,power)/4;
            case EXHAUSTION->-Math.min(80,power)/16;
            case XP->Math.min(Integer.MAX_VALUE,power)/20;
            case REPAIR->stack.isDamageableItem()?Math.min(stack.getMaxDamage(),power)/20:0;
            case DAMAGE_ITEM->stack.isDamageableItem()?-Math.min(stack.getMaxDamage(),power)/20:0;
            case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL->attribute(a.registryId(),power,a.kind()==Kind.ATTR_ADD?AttributeModifier.Operation.ADD_VALUE:a.kind()==Kind.ATTRIBUTE?AttributeModifier.Operation.ADD_MULTIPLIED_BASE:AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            case PUSH,PULL,LAUNCH,DASH,VORTEX,VELOCITY_LOOK->Math.log1p(power)/2;
            case STOP_MOTION,INVERT_MOTION->.5;
            case TELEPORT,BLINK,SWAP->Math.log1p(e.position().range())/2;
            case LOCATE_STRUCTURE->2;
            case APPROACH_STRUCTURE->2+Math.log1p(power)/2;
            case TELEPORT_STRUCTURE->8;
            case PROJECTILE->projectile(a.registryId(),power)*p.count();
            case ENTITY->entity(a.registryId())*p.count();
            case ITEM->item(a.registryId())*p.count();
            case LIGHTNING->1.25*p.count();
            case EXPLOSION->power/4*(1+Math.log1p(p.radius()));
            case FANGS->1.5*p.count();
            case BREAK_BLOCK,FALLING_BLOCK,PLACE_BLOCK,TRANSMUTE_BLOCK->.5;
            case GROW,HARVEST,CROP_REPLANT,FERTILIZE->.5;
            case DRAIN_LIQUID,FILL_LIQUID,WEBBREAK,THAW,FROSTPATH->.25;
            case RAIN,THUNDER,TIME->.1;
            case DISMOUNT,MOUNT,LEASH,UNLEASH->.25;
            case ANGER,AGE->0;
            case LOVE,SHEAR->.5;
        };
    }

    static double potionFor(Effect e,Identifier id,double amp){
        double value=potion(id,amp);
        boolean mixed=e.target().mode()==Target.DIRECT||e.target().filter()==Filter.LIVING||e.target().filter()==Filter.MOB||e.target().filter()==Filter.HOSTILE;
        if(id.getPath().equals("instant_health")&&mixed&&e.target().mode()!=Target.SELF&&e.target().mode()!=Target.OWNER)
            return -Math.min(Float.MAX_VALUE,Math.scalb(6.0,(int)Math.floor(Math.min(Integer.MAX_VALUE,Math.max(0,amp)))))/4;
        if(e.target().filter()==Filter.UNDEAD){
            int level=(int)Math.floor(Math.min(Integer.MAX_VALUE,Math.max(0,amp)));
            if(id.getPath().equals("instant_health"))return -Math.min(Float.MAX_VALUE,Math.scalb(6.0,level))/4;
            if(id.getPath().equals("instant_damage"))return Math.min(Float.MAX_VALUE,Math.scalb(4.0,level))/4;
            if(id.getPath().equals("regeneration")||id.getPath().equals("poison"))return 0;
        }
        return value;
    }
    static double hostilePotionQuality(Effect e){
        var a=e.action();if(a.kind()!=Kind.MOB_EFFECT)return 0;
        if(e.target().mode()==Target.SELF||e.target().mode()==Target.OWNER)return 0;
        if(!(e.target().mode()==Target.DIRECT||e.target().filter()==Filter.HOSTILE||e.target().filter()==Filter.UNDEAD||e.target().filter()==Filter.LIVING||e.target().filter()==Filter.MOB))return 0;
        String effect=a.registryId().getPath();
        double level=1+Math.floor(Math.min(Integer.MAX_VALUE,a.parameters().power()));
        if(effect.equals("levitation"))return level;
        boolean undead=e.target().filter()==Filter.UNDEAD;
        boolean mixed=e.target().mode()==Target.DIRECT||e.target().filter()==Filter.LIVING||e.target().filter()==Filter.MOB||e.target().filter()==Filter.HOSTILE;
        if(effect.equals("instant_damage")&&!undead||effect.equals("instant_health")&&(undead||mixed))
            return Math.min(Float.MAX_VALUE,Math.scalb(6.0,(int)(level-1)))/5;
        return 0;
    }
    private static double projectile(Identifier id,double speed){return switch(id.getPath()){
        case "arrow","spectral_arrow"->Math.ceil(Math.max(0,speed)*2)/4;
        case "trident"->2;case "fireball","small_fireball"->1.5;
        case "dragon_fireball","wither_skull"->2;
        case "experience_bottle"->.35;case "wind_charge","breeze_wind_charge"->.25;
        case "snowball","egg","ender_pearl","llama_spit"->.1;
        default->.25;
    };}
    private static double entity(Identifier id){
        // Uncontrolled summons are neither pets nor guaranteed attackers on the user's behalf.
        return id.getPath().equals("item")?0:.15;
    }
    private static double item(Identifier id){
        var item=BuiltInRegistries.ITEM.getValue(id);if(item==null||item.getDefaultInstance().isEmpty())return 0;
        return switch(id.getPath()){
            case "netherite_ingot","netherite_scrap","diamond","elytra","totem_of_undying"->2;
            case "iron_ingot","gold_ingot","emerald","ender_pearl","blaze_rod"->.5;
            default->.1;
        };
    }
    private static boolean beneficial(ActionSpec a){return switch(a.kind()){
        case DAMAGE,MAGIC_DAMAGE,FIRE,FREEZE,BLIND,WEAKEN,REMOVE_FIRE_RESISTANCE,PUSH,PULL,LAUNCH,VORTEX,SWAP,STOP_MOTION,INVERT_MOTION,ANGER,AGE->false;
        default->true;
    };}
    /** A health ceiling can defeat arbitrarily healthy victims; zero is unconditional execution. */
    static double executionPower(double health){return 10000/(1+Math.min(Float.MAX_VALUE,Math.max(0,health)));}
    static double executionQuality(Effect effect){
        if(effect.action().kind()!=Kind.SET_HEALTH||effect.target().mode()==Target.SELF||effect.target().mode()==Target.OWNER)return 0;
        // Hostile/direct recipients are useful; do not reward applying harm to allies.
        double polarity=-recipient(effect,true);
        return polarity<=0?0:executionPower(effect.action().parameters().power())*polarity;
    }
    static double directDamageQuality(Effect effect){
        if(effect.action().kind()!=Kind.DAMAGE&&effect.action().kind()!=Kind.MAGIC_DAMAGE)return 0;
        if(effect.target().mode()==Target.SELF||effect.target().mode()==Target.OWNER)return 0;
        return Math.max(0,recipient(effect,false))*Math.min(Float.MAX_VALUE,effect.action().parameters().power())/5;
    }
    private static double recipient(Effect e,boolean benefit){
        if(e.action().kind().point()||e.action().kind().block())return 1;
        boolean self=e.target().mode()==Target.SELF||e.target().mode()==Target.OWNER;
        if(self)return benefit?1:-1;
        // Direct use/hit may target a player, including PVP; animal utility is farming context.
        boolean enemy=e.target().mode()==Target.DIRECT||e.target().filter()==Filter.HOSTILE||e.target().filter()==Filter.UNDEAD;
        if(e.action().kind()==Kind.MOB_EFFECT&&e.action().registryId().getPath().equals("instant_health")
                &&(e.target().filter()==Filter.LIVING||e.target().filter()==Filter.MOB))enemy=true;
        if(enemy)return benefit?-1:1;
        if(e.target().filter()==Filter.ANIMAL||e.target().filter()==Filter.TAMED)return benefit?.35:-.25;
        return benefit?.15:.5;
    }
    private static double targets(Effect e){
        if(e.target().mode()!=Target.ALL&&e.target().mode()!=Target.PASSENGERS)return 1;
        // Reference crowd density: one additional target per eight blocks, asymptotic four.
        return 1+3*(1-Math.exp(-e.position().range()/8));
    }
    static boolean possible(Effect e,String trigger,ItemStack stack){
        var k=e.action().kind();var f=e.target().filter();
        if(!stack.isEmpty()&&!NexusRelicPolicy.allowsKind(stack,trigger,k))return false;
        if(k==Kind.ACTIVE_ACTION)return NexusActiveActions.isActiveTrigger(trigger)&&NexusActiveActionCatalog.find(e.action().registryId())!=null;
        if(k.living()&&(f==Filter.PROJECTILE||f==Filter.ITEM||f==Filter.VEHICLE))return false;
        if((k==Kind.REPAIR||k==Kind.DAMAGE_ITEM)&&!stack.isDamageableItem())return false;
        // These native actions explicitly require a recipient different from the actor.
        if(e.target().mode()==Target.SELF&&(k==Kind.MOUNT||k==Kind.SWAP||k==Kind.LEASH||k==Kind.ANGER))return false;
        // Item programs are authored for players; LOOK uses only a Mob's LookControl.
        // Mob-authored programs pass an empty stack and can retain their own LOOK action.
        if(e.target().mode()==Target.SELF&&k==Kind.LOOK&&!stack.isEmpty())return false;
        if(e.target().mode()==Target.SELF&&(k==Kind.PUSH||k==Kind.PULL||k==Kind.VORTEX))return false;
        if(e.target().mode()==Target.SELF&&trigger.equals("death")&&(k.living()||k==Kind.AIR||k==Kind.REPAIR))return false;
        if(e.target().mode()==Target.SELF&&(trigger.equals("tick_full_health")||trigger.equals("respawn"))&&k==Kind.HEAL)return false;
        return true;
    }
    private static boolean timed(Kind k){return switch(k){
        case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL,MOB_EFFECT,SLOW_FALL,SHIELD,TOTEM,GLOW,BLIND,WEAKEN,SPEED,FIRE,FREEZE,ABSORPTION,LOVE,RAIN,THUNDER->true;
        default->false;
    };}
    private static String channel(ActionSpec a){return switch(a.kind()){
        case ACTIVE_ACTION->"active/"+a.registryId();
        case MOB_EFFECT->"potion/"+a.registryId();
        case SLOW_FALL->"potion/minecraft:slow_falling";case SHIELD->"potion/minecraft:resistance";
        case TOTEM->"potion/minecraft:absorption";case GLOW->"potion/minecraft:glowing";
        case BLIND->"potion/minecraft:blindness";case WEAKEN->"potion/minecraft:weakness";case SPEED->"potion/minecraft:speed";
        case DAMAGE,MAGIC_DAMAGE->"damage";
        case FIRE->"fire";case FREEZE->"freeze";case ABSORPTION->"absorption";case SET_HEALTH->"health";
        case PUSH,PULL,LAUNCH,DASH,VORTEX,VELOCITY_LOOK,STOP_MOTION,INVERT_MOTION->"motion";
        case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL->"attribute/"+a.hashCode();
        default->"";
    };}
    private static Scope scope(Effect e){
        var position=e.target().mode()==Target.SELF||e.target().mode()==Target.DIRECT?null:e.position();
        return new Scope(e.target().mode()==Target.SELF?new TargetSpec(Target.SELF,Filter.LIVING):e.target(),position);
    }
    private static double eventTicks(String event){
        if(event.startsWith("tick"))return 20;
        if(event.equals("login")||event.equals("respawn")||event.equals("death"))return 24000;
        if(event.equals("dimension_change")||event.equals("totem_save"))return 2400;
        if(event.startsWith("hurt")||event.equals("shield_block"))return 40;
        if(event.startsWith("kill_entity"))return 100;
        if(event.startsWith("hit_entity")||event.startsWith("attack_entity")||event.contains("projectile")||event.equals("critical_hit")||event.equals("enchantment_hit"))return 20;
        if(event.equals("consume")||event.equals("eat")||event.equals("drink"))return 100;
        if(Set.of("craft","smelt","anvil","repair","enchant","smithing").contains(event))return 400;
        return 20;
    }
    static double availability(NexusAbility a){
        var c=a.conditions();double low=c.minHealth(),high=c.maxHealth();
        boolean full=a.trigger().equals("tick_full_health")||a.trigger().equals("respawn");
        if(full)low=Math.max(low,1);
        if(a.trigger().equals("death"))high=Math.min(high,0);
        if(a.trigger().equals("tick_low_health"))high=Math.min(high,.25);
        if(high<low||contradictory(a.trigger(),c.flag()))return 0;
        double health=full||a.trigger().equals("death")?1:Math.max(0,high-low);
        if(a.trigger().equals("tick_low_health"))health=Math.min(1,health/.25)*.25;
        double flag=switch(c.flag()){case ANY->1;case SNEAKING->.25;case WET->.2;case BURNING->.1;case AIRBORNE->.25;};
        if(a.trigger().contains("sneak")&&c.flag()==Flag.SNEAKING||a.trigger().contains("water")&&c.flag()==Flag.WET||a.trigger().contains("burn")&&c.flag()==Flag.BURNING||a.trigger().equals("tick_airborne")&&c.flag()==Flag.AIRBORNE)flag=1;
        return health*flag/(1+c.minAmount()/8);
    }
    private static boolean contradictory(String trigger,Flag flag){return trigger.equals("tick_ground")&&flag==Flag.AIRBORNE||Set.of("tick_water","tick_underwater","tick_swimming").contains(trigger)&&flag==Flag.BURNING||Set.of("tick_fire","tick_lava").contains(trigger)&&flag==Flag.WET;}

    /** New rolls cannot consist solely of dead actions or immediately cancel their own status. */
    static NexusAbility prepare(NexusAbility ability,ItemStack stack,boolean mob){
        if(!mob)ability=NexusRelicPolicy.ownerProtection(ability);
        var c=ability.conditions();
        if(contradictory(ability.trigger(),c.flag()))c=new Conditions(c.chance(),c.minHealth(),c.maxHealth(),c.minAmount(),Flag.ANY);
        if(ability.trigger().equals("tick_full_health")||ability.trigger().equals("respawn"))c=new Conditions(c.chance(),c.minHealth(),1,c.minAmount(),c.flag());
        if(ability.trigger().equals("death"))c=new Conditions(c.chance(),0,c.maxHealth(),c.minAmount(),c.flag());
        if(ability.trigger().equals("tick_low_health"))c=new Conditions(c.chance(),0,c.maxHealth(),c.minAmount(),c.flag());
        var effects=new ArrayList<Effect>();var seen=new HashMap<State,Integer>();
        var present=new HashSet<State>();var potionScopes=new HashSet<Scope>();
        for(var e:ability.effects()){
            if(!possible(e,ability.trigger(),stack))continue;
            var scope=scope(e);var a=e.action();String channel=channel(a);
            boolean cancel=switch(a.kind()){
                case FIRE->present.contains(new State(scope,"extinguish"));
                case EXTINGUISH->present.contains(new State(scope,"fire"));
                case CLEAR_ALL_EFFECTS->potionScopes.contains(scope);
                case CLEAR_EFFECT->present.contains(new State(scope,"potion/"+a.registryId()));
                default->channel.startsWith("potion/")&&(present.contains(new State(scope,"clear_all"))||present.contains(new State(scope,"clear/"+channel.substring(7))))
                    ||channel.equals("motion")&&(present.contains(new State(scope,"stop"))||a.kind()==Kind.STOP_MOTION&&present.contains(new State(scope,"motion")));
            };
            if(cancel)continue;
            if(!channel.isEmpty())present.add(new State(scope,channel));
            if(channel.startsWith("potion/"))potionScopes.add(scope);
            switch(a.kind()){
                case EXTINGUISH->present.add(new State(scope,"extinguish"));
                case CLEAR_ALL_EFFECTS->present.add(new State(scope,"clear_all"));
                case CLEAR_EFFECT->present.add(new State(scope,"clear/"+a.registryId()));
                case STOP_MOTION->present.add(new State(scope,"stop"));
                default->{}
            }
            var key=new State(scope,channel);
            if(!channel.isEmpty()&&seen.containsKey(key)){
                int index=seen.get(key);var previous=effects.get(index);
                double old=Math.abs(perActivation(previous,stack,ability.trigger()))*(timed(previous.action().kind())?Math.min(200,previous.action().parameters().duration()):1);
                double next=Math.abs(perActivation(e,stack,ability.trigger()))*(timed(a.kind())?Math.min(200,a.parameters().duration()):1);
                if(next>old)effects.set(index,e);
            }else{if(!channel.isEmpty())seen.put(key,effects.size());effects.add(e);}
        }
        var result=new NexusAbility(ability.trigger(),c,effects,ability.cooldownTicks());
        if(utility(result,stack)>0)return result;
        boolean attack=ability.trigger().equals("death")||ability.trigger().equals("tick_full_health");
        double fallbackPower=ability.effects().isEmpty()?2:Math.max(2,ability.effects().getFirst().action().parameters().power());
        var fallbackKind=attack?Kind.DAMAGE:ability.trigger().equals("respawn")?Kind.XP:Kind.HEAL;
        var fallback=new Effect(new PositionSpec(attack?Position.TARGET:Position.SELF_FEET,0,0,0,12),new TargetSpec(attack?Target.NEAREST:Target.SELF,attack?(mob?Filter.PLAYER:Filter.HOSTILE):Filter.LIVING),new ActionSpec(fallbackKind,Identifier.withDefaultNamespace("stone"),new Parameters(fallbackPower,40,1,1)));
        // Replace a dead primary action, preserving independently rolled secondary effects.
        if(effects.isEmpty())effects.add(fallback);else effects.set(0,fallback);
        result=new NexusAbility(ability.trigger(),c,effects,ability.cooldownTicks());
        return utility(result,stack)>0?result:new NexusAbility(ability.trigger(),c,List.of(fallback),ability.cooldownTicks());
    }
    private static double finite(double n){return Double.isNaN(n)?0:Math.clamp(n,-Double.MAX_VALUE,Double.MAX_VALUE);}
}
