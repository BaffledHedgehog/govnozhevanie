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
    public static boolean combat(String event){return event.startsWith("attack_entity")||event.startsWith("hit_entity")
            ||event.startsWith("hurt")||event.startsWith("kill_entity")||event.startsWith("projectile_hit")
            ||Set.of("critical_hit","enchantment_hit","shield_block").contains(event);}
    public static boolean manual(String event){return event.startsWith("use_")||event.equals("release_use")
            ||event.equals("charge")||event.equals("bow_charge")||event.equals("crossbow_charge")||event.equals("trident_charge");}
    public static boolean allowsTrigger(ItemStack stack,String event){
        if(event.equals("death"))return false;
        if(armor(stack)){
            if(event.startsWith("use_")||event.equals("tick_held")||event.startsWith("mine_start")||event.startsWith("block_break")
                    ||event.startsWith("projectile_")||event.startsWith("attack_entity")||event.startsWith("hit_entity"))return false;
        }
        if(weapon(stack)){
            if(Set.of("smelt","craft","anvil","smithing","enchant","repair").contains(event))return false;
            // Axes retain their actual block-mining role; ranged weapons, swords and spears do not.
            if(!stack.is(ItemTags.AXES)&&(event.startsWith("block_break")||event.startsWith("mine_start")))return false;
        }
        return true;
    }
    public static boolean allowsKind(ItemStack stack,String event,Kind kind){
        if(event.equals("smelt"))return smelting(kind);
        if(smelting(kind))return false;
        if(stack.isEmpty())return true; // Mob-authored programs have a separate capability pool.
        if(armor(stack)&&(kind==Kind.SHEAR||kind==Kind.AGE||kind==Kind.LOVE||kind==Kind.LEASH||kind==Kind.UNLEASH))return false;
        if(weapon(stack)&&(kind==Kind.SHEAR||kind==Kind.AGE||kind==Kind.LOVE||kind==Kind.CROP_REPLANT||kind==Kind.FERTILIZE||kind==Kind.GROW))return false;
        // Destructive point effects need an aimed/manual or combat event, not hunger/weather timers.
        if((kind==Kind.LIGHTNING||kind==Kind.EXPLOSION||kind==Kind.FANGS)&&!combat(event)&&!manual(event))return false;
        return true;
    }
    public static double minimumPower(ActionSpec action){
        if(action.registryId().equals(Govnoshevanie2.id("artifact_bow_power")))return .10;
        if(action.kind()==Kind.ATTR_ADD)return .10*temporaryAttributeUnit(action.registryId());
        if(action.kind()==Kind.DAMAGE||action.kind()==Kind.MAGIC_DAMAGE||action.kind()==Kind.HEAL)return 2;
        if(action.kind()==Kind.ATTRIBUTE||action.kind()==Kind.ATTR_MULTIPLY_TOTAL)return .10;
        if(smelting(action.kind()))return .05;
        if(action.kind()==Kind.ACTIVE_ACTION){
            var definition=NexusActiveActionCatalog.find(action.registryId());
            if(definition!=null&&!definition.beneficial())return switch(definition.payload()){
                case IMPACT,ARCANE,EMBER,FROST,THUNDER,VENOM,WITHER,RUPTURE,EXECUTION,LIFE_SIPHON,HUNGER_SIPHON,
                        ARMOR_REND,MOMENTUM,SKY_BREAKER,IMMOLATION,SHATTER,PURGE -> 2;
                default -> 0;
            };
        }
        return 0;
    }
    static double temporaryAttributeUnit(net.minecraft.resources.Identifier id){return switch(id.getPath()){
        case "movement_speed"->.1;case "jump_strength"->.42;case "attack_speed","armor"->4;
        case "max_health"->20;case "attack_damage"->8;case "armor_toughness"->2;
        case "knockback_resistance","explosion_knockback_resistance","movement_efficiency","sweeping_damage_ratio"->.2;
        default->1;
    };}
}
