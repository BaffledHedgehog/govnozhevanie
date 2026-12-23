package dev.govnoshevanie2;

import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Item capabilities constrain events and actions before drawing a program. */
public final class NexusRelicPolicy {
    private NexusRelicPolicy() {}
    public static boolean armor(ItemStack stack){
        var equip=stack.get(DataComponents.EQUIPPABLE);
        return equip!=null&&Set.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET).contains(equip.slot());
    }
    public static boolean weapon(ItemStack stack){
        var item=stack.getItem();
        return item instanceof BowItem||item instanceof CrossbowItem||item instanceof TridentItem
                ||stack.is(ItemTags.SWORDS)||stack.is(ItemTags.SPEARS)||stack.is(ItemTags.AXES);
    }
    public static boolean smelting(Kind kind){return kind==Kind.SMELT_OUTPUT||kind==Kind.SMELT_EXPERIENCE||kind==Kind.SMELT_SPEED;}
    /** Repair a saved impossible item trigger without rerolling its effects or numeric properties. */
    static NexusAbility ownerProtection(ItemStack stack,NexusAbility ability){
        if(ability!=null&&!stack.isEmpty()&&NexusAbilityTriggers.projectileEvent(ability.trigger())
                &&!NexusAbilityTriggers.compatible(ability.trigger(),stack)){
            String trigger;
            if(armor(stack))trigger="hurt";
            else if(stack.has(DataComponents.TOOL)){
                boolean combat=ability.effects().stream().anyMatch(effect->{
                    var action=effect.action();
                    if(action.kind()==Kind.ACTIVE_ACTION){var definition=NexusActiveActionCatalog.find(action.registryId());return definition!=null&&!definition.beneficial();}
                    return effect.target().mode()==Target.DIRECT&&!action.kind().block()
                            ||Set.of(Kind.DAMAGE,Kind.MAGIC_DAMAGE,Kind.FIRE,Kind.FREEZE,Kind.BLIND,Kind.WEAKEN,Kind.ANGER,Kind.SET_HEALTH).contains(action.kind());
                });
                trigger=combat?"hit_entity":"block_break";
            }else if(stack.has(DataComponents.CONSUMABLE))trigger="consume";
            else if(stack.getItem() instanceof BlockItem)trigger="block_place";
            else trigger="use_air";
            if(!NexusAbilityTriggers.compatible(trigger,stack))trigger="use_air";
            ability=new NexusAbility(trigger,ability.conditions(),ability.effects(),ability.cooldownTicks());
        }
        return ownerProtection(ability);
    }
    /** A defensive item proc on taking damage protects its bearer, not a random animal. */
    static NexusAbility ownerProtection(NexusAbility ability){
        if(ability!=null){
            String replacement=switch(ability.trigger()){
                case "login"->"dimension_change";
                default->ability.trigger();
            };
            if(!replacement.equals(ability.trigger()))ability=new NexusAbility(replacement,ability.conditions(),ability.effects(),ability.cooldownTicks());
        }
        if(ability==null||!(ability.trigger().startsWith("hurt")||ability.trigger().equals("shield_block")))return ability;
        java.util.ArrayList<Effect> repaired=null;
        for(int i=0;i<ability.effects().size();i++){
            var effect=ability.effects().get(i);var action=effect.action();
            boolean protection=switch(action.kind()){
                case HEAL,ABSORPTION,SLOW_FALL,SHIELD,TOTEM,SPEED,AIR,FOOD,SATURATION,FEED_FULL,EXTINGUISH,REPAIR,CLEAR_ALL_EFFECTS->true;
                case MOB_EFFECT->net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.get(action.registryId()).map(h->h.value().isBeneficial()).orElse(false);
                case CLEAR_EFFECT->net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.get(action.registryId()).map(h->!h.value().isBeneficial()).orElse(false);
                default->false;
            };
            if(!protection)continue;
            var position=new PositionSpec(Position.SELF_FEET,0,0,0,effect.position().range());
            var target=new TargetSpec(Target.SELF,Filter.LIVING);
            if(position.equals(effect.position())&&target.equals(effect.target()))continue;
            if(repaired==null)repaired=new java.util.ArrayList<>(ability.effects());
            repaired.set(i,new Effect(position,target,action));
        }
        return repaired==null?ability:new NexusAbility(ability.trigger(),ability.conditions(),repaired,ability.cooldownTicks());
    }
    public static boolean combat(String event){return event.startsWith("attack_entity")||event.startsWith("hit_entity")
            ||event.startsWith("hurt")||event.startsWith("kill_entity")||event.startsWith("projectile_hit")
            ||Set.of("critical_hit","enchantment_hit","shield_block").contains(event);}
    public static boolean manual(String event){return event.startsWith("use_")||event.equals("release_use")
            ||event.equals("charge")||event.equals("bow_charge")||event.equals("crossbow_charge")||event.equals("trident_charge");}
    public static boolean allowsTrigger(ItemStack stack,String event){
        if(Set.of("death","login","respawn").contains(event))return false;
        if(armor(stack)){
            if(event.startsWith("use_")||event.equals("tick_held")||event.startsWith("mine_start")||event.startsWith("block_break")
                    ||event.startsWith("projectile_")||event.startsWith("attack_entity")||event.startsWith("hit_entity"))return false;
        }
        if(weapon(stack)){
            if(Set.of("smelt","craft").contains(event))return false;
            // Axes retain their actual block-mining role; ranged weapons, swords and spears do not.
            if(!stack.is(ItemTags.AXES)&&(event.startsWith("block_break")||event.startsWith("mine_start")))return false;
        }
        return true;
    }
    public static boolean allowsKind(ItemStack stack,String event,Kind kind){
        if(NexusStructureAbilities.structure(kind))return !stack.isEmpty()&&event.startsWith("use_")&&NexusStructureAbilities.generationAvailable();
        if(event.equals("smelt"))return smelting(kind);
        if(smelting(kind))return false;
        if(stack.isEmpty())return true; // Mob-authored programs have a separate capability pool.
        if(NexusContextualAbilities.EVENTS.contains(event))return NexusContextualAbilities.kinds(event,stack).contains(kind);
        if(kind==Kind.CLEAR_FREEZE)return false;
        // A terrain-specific job needs an aimed interaction, not a simultaneous
        // rare environment state and a matching block several blocks underground.
        if(contextualBlock(kind)&&!blockInteraction(event))return false;
        if(armor(stack)&&(kind==Kind.SHEAR||kind==Kind.AGE||kind==Kind.LOVE||kind==Kind.LEASH||kind==Kind.UNLEASH))return false;
        if(weapon(stack)&&(kind==Kind.SHEAR||kind==Kind.AGE||kind==Kind.LOVE||kind==Kind.CROP_REPLANT||kind==Kind.FERTILIZE||kind==Kind.GROW))return false;
        // Destructive point effects need an aimed/manual or combat event, not hunger/weather timers.
        if((kind==Kind.LIGHTNING||kind==Kind.EXPLOSION||kind==Kind.FANGS)&&!combat(event)&&!manual(event))return false;
        return true;
    }
    public static double minimumPower(ActionSpec action){
        if(action.kind()==Kind.APPROACH_STRUCTURE)return 64;
        if(Set.of(Kind.PUSH,Kind.PULL,Kind.LAUNCH,Kind.DASH,Kind.VORTEX,Kind.VELOCITY_LOOK).contains(action.kind()))return .5;
        if(action.kind()==Kind.AIR)return 60;
        if(Set.of(Kind.XP,Kind.FOOD,Kind.REPAIR,Kind.DAMAGE_ITEM,Kind.ABSORPTION,Kind.PROJECTILE).contains(action.kind()))return 1;
        if(action.kind()==Kind.SATURATION)return .25;
        if(action.registryId().equals(Govnoshevanie2.id("artifact_bow_power")))return .10;
        if(action.kind()==Kind.ATTR_ADD)return .10*temporaryAttributeUnit(action.registryId());
        if(action.kind()==Kind.DAMAGE||action.kind()==Kind.MAGIC_DAMAGE||action.kind()==Kind.HEAL||action.kind()==Kind.FANGS)return 2;
        if(action.kind()==Kind.ATTRIBUTE||action.kind()==Kind.ATTR_MULTIPLY_TOTAL)return .10;
        if(smelting(action.kind()))return .05;
        if(action.kind()==Kind.ACTIVE_ACTION){
            var definition=NexusActiveActionCatalog.find(action.registryId());
            if(definition!=null)return switch(definition.payload()){
                case IMPACT,ARCANE,EMBER,FROST,THUNDER,VENOM,WITHER,RUPTURE,EXECUTION,LIFE_SIPHON,HUNGER_SIPHON,
                        ARMOR_REND,MOMENTUM,SKY_BREAKER,IMMOLATION,SHATTER,PURGE,BOUNTY,GRAVITY,REPULSION,UPLIFT,
                        DOWNDRAFT,DISARM,MEND,REJUVENATE,BULWARK,CLEANSE,FEATHER,VITALITY,FORTIFY,FURY,REFLECT,RESUPPLY -> 2;
                default -> 0;
            };
        }
        return 0;
    }
    static boolean contextualBlock(Kind kind){return switch(kind){
        case WEBBREAK,GROW,HARVEST,CROP_REPLANT,FERTILIZE,THAW,FROSTPATH,DRAIN_LIQUID,FILL_LIQUID->true;
        default->false;
    };}
    private static boolean blockInteraction(String event){return event.startsWith("use_")||event.startsWith("mine_start")
            ||event.startsWith("block_break")||Set.of("block_place","strip","till","flatten","brush","wax","scrape","unwax").contains(event);}
    static Conditions usableConditions(String event,Conditions conditions){
        boolean contextual=NexusContextualAbilities.EVENTS.contains(event)||event.startsWith("tick_")||event.startsWith("hurt_")||event.startsWith("hit_entity_")
                ||event.endsWith("_sneaking")||event.endsWith("_sprinting")||event.endsWith("_start")||event.endsWith("_stop");
        if(contextual)return new Conditions(conditions.chance(),0,1,0,Flag.ANY);
        if(conditions.flag()!=Flag.ANY)return new Conditions(conditions.chance(),0,1,0,conditions.flag());
        return conditions;
    }
    static boolean timedBenefit(ActionSpec action){return switch(action.kind()){
        case MOB_EFFECT,ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL,SLOW_FALL,SHIELD,TOTEM,BLIND,WEAKEN,SPEED,ABSORPTION,LOVE,FIRE,FREEZE->true;
        case ACTIVE_ACTION->NexusActiveActionCatalog.find(action.registryId())!=null;
        default->false;
    };}
    /** One generation-time expansion. Calibration never scales these durations/ranges back down. */
    static Parameters usableParameters(ActionSpec action){
        var p=action.parameters();int duration=p.duration();double radius=p.radius();
        if(timedBenefit(action))duration=(int)Math.min(Integer.MAX_VALUE,Math.max(200,15L*duration));
        if(action.kind()==Kind.ACTIVE_ACTION)radius=Math.max(6,Math.min(Double.MAX_VALUE,radius*4));
        return new Parameters(Math.max(p.power(),minimumPower(action)),duration,radius,p.count());
    }
    static double temporaryAttributeUnit(net.minecraft.resources.Identifier id){return switch(id.getPath()){
        case "movement_speed"->.1;case "jump_strength"->.42;case "attack_speed","armor"->4;
        case "max_health"->20;case "attack_damage"->8;case "armor_toughness"->2;
        case "knockback_resistance","explosion_knockback_resistance","movement_efficiency","sweeping_damage_ratio"->.2;
        default->1;
    };}
}
