package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.tags.ItemTags;
import java.util.*;

/** Capability checks retain native component invariants and the original base item. */
public final class NexusItemComponentGenerator {
    private NexusItemComponentGenerator() {}
    public static void apply(ItemStack stack,RandomSource random,int depth,double quality){
        if(stack.isEmpty())return;
        stack.setCount(1);stack.set(DataComponents.MAX_STACK_SIZE,1);
        double strength=Math.expm1(Math.min(Math.log(Double.MAX_VALUE),Math.max(0,quality)*Math.log(5)));
        if(stack.isDamageableItem()&&random.nextBoolean()){
            int max=stack.getMaxDamage(),damage=stack.getDamageValue();int next=(int)Math.min(Integer.MAX_VALUE,Math.max(1,max*(1+rarity(random,1+strength,4))));
            stack.set(DataComponents.MAX_DAMAGE,next);stack.set(DataComponents.DAMAGE,(int)Math.min(next-1,(double)damage*next/Math.max(1,max)));
        }
        if(random.nextBoolean()){
            var attributes=stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY);
            var applicable=BuiltInRegistries.ATTRIBUTE.listElements().filter(holder->DefaultAttributes.getSupplier(net.minecraft.world.entity.EntityTypes.PLAYER).hasAttribute(holder)).toList();
            var attribute=applicable.get(random.nextInt(applicable.size()));
            double amount=rarity(random,.03*(1+strength),4);
            attributes=attributes.withModifierAdded(attribute,new AttributeModifier(Govnoshevanie2.id("artifact/"+Long.toUnsignedString(random.nextLong(),36)),amount,AttributeModifier.Operation.ADD_VALUE),group(stack));
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS,attributes);
        }
        var equippable=stack.get(DataComponents.EQUIPPABLE);
        if(equippable!=null&&random.nextBoolean())stack.set(DataComponents.EQUIPPABLE,new net.minecraft.world.item.equipment.Equippable(equippable.slot(),equippable.equipSound(),equippable.assetId(),equippable.cameraOverlay(),equippable.allowedEntities(),equippable.dispensable(),equippable.swappable(),false,equippable.equipOnInteract(),equippable.canBeSheared(),equippable.shearingSound()));
        var repairable=stack.get(DataComponents.REPAIRABLE);
        if(repairable!=null&&stack.isDamageableItem()&&random.nextInt(4)==0){var materials=new ArrayList<>(repairable.items().stream().toList());materials.add(Items.IRON_INGOT.builtInRegistryHolder());stack.set(DataComponents.REPAIRABLE,new net.minecraft.world.item.enchantment.Repairable(net.minecraft.core.HolderSet.direct(materials)));}
        if(stack.has(DataComponents.REPAIR_COST)&&random.nextBoolean())stack.set(DataComponents.REPAIR_COST,0);
        var tool=stack.get(DataComponents.TOOL);if(tool!=null&&random.nextBoolean())stack.set(DataComponents.TOOL,new Tool(tool.rules(),(float)Math.min(Float.MAX_VALUE,tool.defaultMiningSpeed()*(1+rarity(random,1+strength,4))),tool.damagePerBlock(),tool.canDestroyBlocksInCreative()));
        var food=stack.get(DataComponents.FOOD);if(food!=null&&stack.has(DataComponents.CONSUMABLE)&&random.nextBoolean())stack.set(DataComponents.FOOD,new FoodProperties(integer(food.nutrition()+rarity(random,4*(1+strength),4)),floating(food.saturation()+rarity(random,2*(1+strength),4)),food.canAlwaysEat()));
        var consumable=stack.get(DataComponents.CONSUMABLE);if(consumable!=null&&random.nextBoolean())stack.set(DataComponents.CONSUMABLE,new Consumable(floating(rarity(random,consumable.consumeSeconds(),3)),consumable.animation(),consumable.sound(),consumable.hasConsumeParticles(),consumable.onConsumeEffects()));
        var potion=stack.get(DataComponents.POTION_CONTENTS);if(potion!=null&&random.nextBoolean()){
            var effects=new ArrayList<>(potion.customEffects());var all=BuiltInRegistries.MOB_EFFECT.listElements().toList();if(!all.isEmpty())effects.add(new MobEffectInstance(all.get(random.nextInt(all.size())),Math.max(1,integer(1+rarity(random,600*(1+strength),4))),integer(rarity(random,1+strength,4))));
            stack.set(DataComponents.POTION_CONTENTS,new PotionContents(potion.potion(),potion.customColor(),List.copyOf(effects),potion.customName()));
        }
        if(stack.has(DataComponents.DYED_COLOR))stack.set(DataComponents.DYED_COLOR,new DyedItemColor(random.nextInt(0x1000000)));
        if(random.nextInt(4)==0)stack.set(DataComponents.RARITY,Rarity.values()[random.nextInt(Rarity.values().length)]);
        if(random.nextInt(4)==0)stack.set(DataComponents.USE_COOLDOWN,new UseCooldown(Math.max(Float.MIN_VALUE,floating(rarity(random,2,4)))));
        if(!stack.has(DataComponents.CUSTOM_NAME)&&random.nextInt(5)==0)stack.set(DataComponents.CUSTOM_NAME,Component.translatable("item.govnoshevanie2.nexus_ability.name",stack.getHoverName()).withStyle(style->style.withItalic(false)));
    }
    private static double rarity(RandomSource random,double scale,double tail){return NexusRarity.sample(random::nextDouble,Math.min(Double.MAX_VALUE,scale),tail);}
    private static int integer(double value){return (int)Math.max(0,Math.min(Integer.MAX_VALUE,value));}
    private static float floating(double value){return (float)Math.max(0,Math.min(Float.MAX_VALUE,value));}
    private static EquipmentSlotGroup group(ItemStack stack){
        var equipment=stack.get(DataComponents.EQUIPPABLE);if(equipment==null)return EquipmentSlotGroup.MAINHAND;
        return switch(equipment.slot()){case HEAD->EquipmentSlotGroup.HEAD;case CHEST->EquipmentSlotGroup.CHEST;case LEGS->EquipmentSlotGroup.LEGS;case FEET->EquipmentSlotGroup.FEET;case OFFHAND->EquipmentSlotGroup.OFFHAND;case BODY->EquipmentSlotGroup.BODY;default->EquipmentSlotGroup.MAINHAND;};
    }
    public static double utility(ItemStack stack){
        if(stack.isEmpty())return 0;var base=stack.getItem().getDefaultInstance();double total=0;
        if(stack.isDamageableItem()&&base.isDamageableItem())total+=Math.max(0,(double)stack.getMaxDamage()/Math.max(1,base.getMaxDamage())-1);
        var attrs=stack.get(DataComponents.ATTRIBUTE_MODIFIERS);if(attrs!=null)for(var entry:attrs.modifiers())if(entry.modifier().id().getNamespace().equals(Govnoshevanie2.ID)&&entry.modifier().id().getPath().startsWith("artifact/"))total+=NexusItemAbilityGenerator.attributeUtility(entry.attribute().unwrapKey().map(key->key.identifier()).orElse(Govnoshevanie2.id("unknown")),entry.modifier().amount());
        var tool=stack.get(DataComponents.TOOL);var original=base.get(DataComponents.TOOL);if(tool!=null&&original!=null)total+=Math.max(0,tool.defaultMiningSpeed()-original.defaultMiningSpeed())/4;
        var food=stack.get(DataComponents.FOOD);var originalFood=base.get(DataComponents.FOOD);if(food!=null&&originalFood!=null)total+=Math.max(0,food.nutrition()-originalFood.nutrition())/4.0+Math.max(0,food.saturation()-originalFood.saturation())/8;
        var potion=stack.get(DataComponents.POTION_CONTENTS);if(potion!=null)for(var effect:potion.customEffects())if(effect.getEffect().value().isBeneficial())total+=(1.0+effect.getAmplifier())*effect.getDuration()/200.0;
        var consumable=stack.get(DataComponents.CONSUMABLE);var originalConsumable=base.get(DataComponents.CONSUMABLE);if(consumable!=null&&originalConsumable!=null)total+=Math.max(0,originalConsumable.consumeSeconds()/Math.max(Float.MIN_VALUE,consumable.consumeSeconds())-1);
        var equip=stack.get(DataComponents.EQUIPPABLE);var originalEquip=base.get(DataComponents.EQUIPPABLE);if(equip!=null&&originalEquip!=null&&originalEquip.damageOnHurt()&&!equip.damageOnHurt())total+=1;
        return Double.isFinite(total)?total:Double.MAX_VALUE;
    }

}
