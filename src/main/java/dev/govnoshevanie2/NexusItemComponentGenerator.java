package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.EquipmentSlot;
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
            var roll=NexusItemAttributeGenerator.roll(random,strength);
            attributes=attributes.withModifierAdded(roll.attribute(),roll.modifier(),group(stack));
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
        return switch(equipment.slot()){case HEAD->EquipmentSlotGroup.HEAD;case CHEST->EquipmentSlotGroup.CHEST;case LEGS->EquipmentSlotGroup.LEGS;case FEET->EquipmentSlotGroup.FEET;case OFFHAND->EquipmentSlotGroup.OFFHAND;default->EquipmentSlotGroup.MAINHAND;};
    }
    public static double utility(ItemStack stack){
        return Math.max(0,signedUtility(stack));
    }
    /** Practical floor: logarithmic rarity alone hides extreme native mining bonuses. */
    static double practicalQuality(ItemStack stack){
        if(stack.isEmpty())return 0;
        var base=stack.getItem().getDefaultInstance();
        double mining=0,durability=0;
        var tool=stack.get(DataComponents.TOOL);var original=base.get(DataComponents.TOOL);
        if(tool!=null&&original!=null)
            mining+=Math.max(0,tool.defaultMiningSpeed()-original.defaultMiningSpeed())/20;
        var attrs=stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if(attrs!=null)for(var entry:attrs.modifiers()){
            var modifier=entry.modifier();
            if(!modifier.id().getNamespace().equals(Govnoshevanie2.ID)
                    ||!modifier.id().getPath().startsWith("artifact/")||!usableSlot(stack,entry.slot()))continue;
            String id=entry.attribute().unwrapKey().map(key->key.identifier().getPath()).orElse("");
            double units=switch(id){
                case "block_break_speed","mining_speed"->20;
                // Efficiency applies only to blocks the held tool is suited for.
                case "mining_efficiency"->80;
                default->0;
            };
            if(units>0)mining+=Math.max(0,NexusAbilityMetrics.attribute(
                    entry.attribute().unwrapKey().orElseThrow().identifier(),modifier.amount(),modifier.operation()))/units;
        }
        if(stack.isDamageableItem()&&base.isDamageableItem())
            durability=.5*Math.log(Math.max(1,(double)stack.getMaxDamage()/base.getMaxDamage()))/Math.log(2);
        var generatedAttributes=new com.google.gson.JsonArray();
        if(attrs!=null)for(var entry:attrs.modifiers()){
            var modifier=entry.modifier();
            if(!modifier.id().getNamespace().equals(Govnoshevanie2.ID)
                    ||!modifier.id().getPath().startsWith("artifact/")||!usableSlot(stack,entry.slot()))continue;
            generatedAttributes.add(NexusJson.object("id",modifier.id().toString(),"attribute",entry.attribute().unwrapKey().orElseThrow().identifier().toString(),
                    "operation",switch(modifier.operation()){case ADD_VALUE->"add_value";case ADD_MULTIPLIED_BASE->"add_multiplied_base";case ADD_MULTIPLIED_TOTAL->"add_multiplied_total";},"amount",modifier.amount()));
        }
        return Math.min(Double.MAX_VALUE,Math.max(mining,NexusEnchantmentUtility.attributeScore(generatedAttributes))+durability);
    }
    static double signedUtility(ItemStack stack){
        if(stack.isEmpty())return 0;var base=stack.getItem().getDefaultInstance();double total=0;
        if(stack.isDamageableItem()&&base.isDamageableItem())total+=Math.max(0,(double)stack.getMaxDamage()/Math.max(1,base.getMaxDamage())-1);
        var attrs=stack.get(DataComponents.ATTRIBUTE_MODIFIERS);if(attrs!=null)for(var entry:attrs.modifiers())if(entry.modifier().id().getNamespace().equals(Govnoshevanie2.ID)&&entry.modifier().id().getPath().startsWith("artifact/")&&usableSlot(stack,entry.slot()))total+=NexusAbilityMetrics.attribute(entry.attribute().unwrapKey().map(key->key.identifier()).orElse(Govnoshevanie2.id("unknown")),entry.modifier().amount(),entry.modifier().operation());
        var tool=stack.get(DataComponents.TOOL);var original=base.get(DataComponents.TOOL);if(tool!=null&&original!=null)total+=Math.max(0,tool.defaultMiningSpeed()-original.defaultMiningSpeed())/4;
        var food=stack.get(DataComponents.FOOD);var originalFood=base.get(DataComponents.FOOD);
        if(food!=null&&stack.has(DataComponents.CONSUMABLE)){
            double old=originalFood==null?0:foodValue(originalFood),cycle=consumeCycle(stack),oldCycle=consumeCycle(base);
            total+=foodValue(food)*oldCycle/cycle-old;
        }
        // The selected native potion is an item variant, not an artifact bonus.
        var potionBase=base;var potion=stack.get(DataComponents.POTION_CONTENTS);
        if(potion!=null){
            potionBase=base.copy();var originalPotion=base.getOrDefault(DataComponents.POTION_CONTENTS,PotionContents.EMPTY);
            potionBase.set(DataComponents.POTION_CONTENTS,new PotionContents(potion.potion(),potion.customColor(),originalPotion.customEffects(),potion.customName()));
        }
        total+=potionUtility(stack)-potionUtility(potionBase);
        var equip=stack.get(DataComponents.EQUIPPABLE);var originalEquip=base.get(DataComponents.EQUIPPABLE);if(equip!=null&&originalEquip!=null&&originalEquip.damageOnHurt()&&!equip.damageOnHurt())total+=1;
        return Double.isNaN(total)?0:Math.clamp(total,-Double.MAX_VALUE,Double.MAX_VALUE);
    }

    private static boolean usableSlot(ItemStack stack,EquipmentSlotGroup group){
        if(group.test(EquipmentSlot.MAINHAND)||group.test(EquipmentSlot.OFFHAND))return true;
        var equip=stack.get(DataComponents.EQUIPPABLE);
        return equip!=null&&switch(equip.slot()){case HEAD,CHEST,LEGS,FEET->group.test(equip.slot());default->false;};
    }
    private static double foodValue(FoodProperties food){return Math.min(20,food.nutrition())/4.0+Math.min(20,food.saturation())/8.0;}
    private static double consumeCycle(ItemStack stack){
        var consumable=stack.get(DataComponents.CONSUMABLE);var cooldown=stack.get(DataComponents.USE_COOLDOWN);
        return Math.max(.05,(consumable==null?0:consumable.consumeSeconds())+(cooldown==null?0:cooldown.seconds()));
    }
    private static double potionUtility(ItemStack stack){
        var contents=stack.get(DataComponents.POTION_CONTENTS);if(contents==null)return 0;
        boolean thrown=stack.getItem() instanceof SplashPotionItem||stack.getItem() instanceof LingeringPotionItem;
        if(!thrown&&!stack.has(DataComponents.CONSUMABLE))return 0;
        // Native status instances overlap; their values cannot simply be summed.
        var strongest=new HashMap<net.minecraft.resources.Identifier,Double>();
        for(var effect:contents.getAllEffects()){
            var id=BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value());
            double value=NexusAbilityMetrics.potion(id,effect.getAmplifier());
            boolean instant=Set.of("instant_health","instant_damage","saturation").contains(id.getPath());
            double uptime=instant||effect.getDuration()<0?1:Math.min(1,effect.getDuration()/200.0);
            value*=uptime*(thrown?-1:1);
            strongest.merge(id,value,(first,second)->Math.abs(first)>=Math.abs(second)?first:second);
        }
        double sum=0;for(double value:strongest.values())sum+=value;
        return sum*Math.min(1,10/consumeCycle(stack));
    }

}
