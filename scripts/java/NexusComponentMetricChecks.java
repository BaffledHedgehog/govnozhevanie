package dev.govnoshevanie2;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.UseCooldown;

/** Native component fixtures: baseline, usable slots, saturation, overlap and cadence. */
public final class NexusComponentMetricChecks {
    public static void run(List<String> checks){
        require(value(new ItemStack(Items.APPLE))==0,"ordinary food is not an artifact bonus");
        require(value(new ItemStack(Items.DIAMOND_CHESTPLATE))==0,"ordinary armor modifiers are not artifact bonuses");

        var full=new ItemStack(Items.APPLE);full.set(DataComponents.FOOD,new FoodProperties(20,20,false));
        var overflow=full.copy();overflow.set(DataComponents.FOOD,new FoodProperties(Integer.MAX_VALUE,Float.MAX_VALUE,false));
        require(value(full)>0&&close(value(full),value(overflow)),"food native hunger/saturation limits must stop quality inflation");
        var slow=full.copy();slow.set(DataComponents.USE_COOLDOWN,new UseCooldown(30,Optional.empty()));
        require(value(slow)<value(full),"use cooldown must reduce food throughput");

        var inactive=new ItemStack(Items.STICK);
        inactive.set(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY.withModifierAdded(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(Govnoshevanie2.id("artifact/check"),40,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.CHEST));
        require(value(inactive)==0,"unwearable chest-only modifier cannot help a stick");
        var active=inactive.copy();active.set(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY.withModifierAdded(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(Govnoshevanie2.id("artifact/check"),40,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
        require(value(active)>0,"held attack modifier is useful");

        var speed=potion(Items.POTION,new MobEffectInstance(MobEffects.SPEED,200,0));
        var ordinaryPotion=new ItemStack(Items.POTION);ordinaryPotion.set(DataComponents.POTION_CONTENTS,new PotionContents(Potions.SWIFTNESS));
        require(value(ordinaryPotion)==0,"selected native potion is a baseline item variant");
        var longSpeed=potion(Items.POTION,new MobEffectInstance(MobEffects.SPEED,1000000,0));
        require(value(speed)>0&&close(value(speed),value(longSpeed)),"duration above reference uptime cannot grow forever");
        var duplicate=potion(Items.POTION,new MobEffectInstance(MobEffects.SPEED,200,0),new MobEffectInstance(MobEffects.SPEED,200,0));
        require(close(value(speed),value(duplicate)),"identical native effects overlap rather than double");
        var unusable=potion(Items.STICK,new MobEffectInstance(MobEffects.SPEED,200,0));
        require(value(unusable)==0,"potion data on an unusable item is worthless");
        var poison=potion(Items.POTION,new MobEffectInstance(MobEffects.POISON,200,0));
        var thrownPoison=potion(Items.SPLASH_POTION,new MobEffectInstance(MobEffects.POISON,200,0));
        require(value(poison)==0&&value(thrownPoison)>0,"harmful drink and offensive splash require opposite recipient polarity");
        var mixed=potion(Items.POTION,new MobEffectInstance(MobEffects.SPEED,200,0),new MobEffectInstance(MobEffects.POISON,200,0));
        require(value(mixed)<value(speed),"negative potion effects must reduce net quality");
        checks.add("artifact components: native baselines, hunger/saturation ceilings, cooldown, usable attribute slots, potion polarity/overlap/uptime");
    }
    private static ItemStack potion(net.minecraft.world.item.Item item,MobEffectInstance...effects){
        var stack=new ItemStack(item);stack.set(DataComponents.POTION_CONTENTS,new PotionContents(Optional.empty(),Optional.empty(),List.of(effects),Optional.empty()));return stack;
    }
    private static double value(ItemStack stack){return NexusItemComponentGenerator.utility(stack);}
    private static boolean close(double left,double right){return Math.abs(left-right)<1e-8;}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
