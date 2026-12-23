package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.ItemStackComponentsAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodProperties;
import java.util.*;

/** Creation-only interpolation of generated bonuses; no inventory/world item is visited. */
final class NexusRelicBudget {
    private static final String MARKER="gv2_nexus_artifact",ACTION="gv2_nexus_item_action";
    private final ItemStack stack,source,base;
    NexusRelicBudget(ItemStack stack,ItemStack intrinsic){this.stack=stack;source=stack.copy();base=intrinsic;}

    static ItemStack intrinsic(ItemStack template){
        var result=template.copy();var nativeItem=template.getItem().getDefaultInstance();
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
            var old=result.get(type);if(old==null)continue;var kept=new ItemEnchantments.Mutable(old);
            for(var holder:old.keySet())if(NexusArtifacts.generated(holder.unwrapKey().map(key->key.identifier()).orElse(null)))kept.set(holder,0);
            result.set(type,kept.toImmutable());
        }
        result.copyFrom(Content.NEXUS_ABILITY,nativeItem);
        var attributes=result.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if(attributes!=null){var kept=new ArrayList<net.minecraft.world.item.component.ItemAttributeModifiers.Entry>();
            var authored=nativeItem.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY).modifiers();
            for(var entry:attributes.modifiers())if(!generated(entry)||authored.contains(entry))kept.add(entry);
            result.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(kept));
        }
        var data=result.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        if(data.contains(MARKER)){
            // These raw templates already carry a prior generated component roll, not an authored base.
            for(var type:List.of(DataComponents.MAX_DAMAGE,DataComponents.DAMAGE,DataComponents.TOOL,DataComponents.FOOD,DataComponents.CONSUMABLE,DataComponents.POTION_CONTENTS,DataComponents.EQUIPPABLE))result.copyFrom(type,nativeItem);
            data.remove(MARKER);
        }
        var action=data.getCompoundOrEmpty(ACTION);String program=action.getStringOr("program","");
        if(program.startsWith(Govnoshevanie2.ID+":nexus/")&&program.contains("/program/"))data.remove(ACTION);
        if(data.isEmpty())result.remove(DataComponents.CUSTOM_DATA);else result.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
        return result;
    }
    private static boolean generated(ItemAttributeModifiers.Entry entry){var id=entry.modifier().id();return id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("artifact/");}
    private static double blend(double origin,double target,double scale){return target+(origin-target)*scale;}
    private static int integer(double value){return (int)Math.clamp(value,0,Integer.MAX_VALUE);}

    void apply(double scale){
        ((ItemStackComponentsAccess)(Object)stack).gv2$components().restorePatch(source.getComponentsPatch());
        var ability=source.get(Content.NEXUS_ABILITY);
        if(ability!=null&&!Objects.equals(ability,base.get(Content.NEXUS_ABILITY)))stack.set(Content.NEXUS_ABILITY,NexusRelicAppraisal.scaledForBudget(ability,scale,stack));
        var attrs=source.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if(attrs!=null){var entries=new ArrayList<ItemAttributeModifiers.Entry>();
            var authored=base.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY).modifiers();
            for(var entry:attrs.modifiers()){
                var modifier=entry.modifier();
                boolean benefit=generated(entry)&&!authored.contains(entry)&&NexusAbilityMetrics.attribute(entry.attribute().unwrapKey().orElseThrow().identifier(),modifier.amount(),modifier.operation())>0;
                entries.add(benefit?new ItemAttributeModifiers.Entry(entry.attribute(),new AttributeModifier(modifier.id(),modifier.amount()*scale,modifier.operation()),entry.slot(),entry.display()):entry);
            }
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(entries));
        }
        for(var type:List.of(DataComponents.ENCHANTMENTS,DataComponents.STORED_ENCHANTMENTS)){
            var old=source.get(type);if(old==null)continue;var changed=new ItemEnchantments.Mutable(old);
            for(var entry:old.entrySet())if(NexusArtifacts.generated(entry.getKey().unwrapKey().map(key->key.identifier()).orElse(null)))changed.set(entry.getKey(),1+integer((entry.getIntValue()-1d)*scale));
            stack.set(type,changed.toImmutable());
        }
        if(source.isDamageableItem()&&base.isDamageableItem()&&source.getMaxDamage()>base.getMaxDamage()){
            int maximum=Math.max(1,integer(blend(source.getMaxDamage(),base.getMaxDamage(),scale)));
            stack.set(DataComponents.MAX_DAMAGE,maximum);stack.set(DataComponents.DAMAGE,Math.min(maximum-1,integer((double)source.getDamageValue()*maximum/source.getMaxDamage())));
            stack.set(DataComponents.MAX_STACK_SIZE,1);
        }
        var tool=source.get(DataComponents.TOOL);var nativeTool=base.get(DataComponents.TOOL);
        if(tool!=null&&nativeTool!=null&&tool.defaultMiningSpeed()>nativeTool.defaultMiningSpeed())stack.set(DataComponents.TOOL,new Tool(tool.rules(),(float)blend(tool.defaultMiningSpeed(),nativeTool.defaultMiningSpeed(),scale),tool.damagePerBlock(),tool.canDestroyBlocksInCreative()));
        var food=source.get(DataComponents.FOOD);var nativeFood=base.get(DataComponents.FOOD);
        if(food!=null&&source.has(DataComponents.CONSUMABLE)){
            int nutrition=nativeFood==null?0:nativeFood.nutrition();float saturation=nativeFood==null?0:nativeFood.saturation();
            stack.set(DataComponents.FOOD,new FoodProperties(integer(blend(food.nutrition(),Math.min(nutrition,food.nutrition()),scale)),(float)blend(food.saturation(),Math.min(saturation,food.saturation()),scale),food.canAlwaysEat()));
        }
        var consume=source.get(DataComponents.CONSUMABLE);var nativeConsume=base.get(DataComponents.CONSUMABLE);
        if(consume!=null&&nativeConsume!=null&&consume.consumeSeconds()<nativeConsume.consumeSeconds())stack.set(DataComponents.CONSUMABLE,new Consumable((float)blend(consume.consumeSeconds(),nativeConsume.consumeSeconds(),scale),consume.animation(),consume.sound(),consume.hasConsumeParticles(),consume.onConsumeEffects()));
        var equip=source.get(DataComponents.EQUIPPABLE);var nativeEquip=base.get(DataComponents.EQUIPPABLE);
        if(equip!=null&&nativeEquip!=null&&nativeEquip.damageOnHurt()&&!equip.damageOnHurt()&&scale<1)stack.set(DataComponents.EQUIPPABLE,new net.minecraft.world.item.equipment.Equippable(equip.slot(),equip.equipSound(),equip.assetId(),equip.cameraOverlay(),equip.allowedEntities(),equip.dispensable(),equip.swappable(),true,equip.equipOnInteract(),equip.canBeSheared(),equip.shearingSound()));
        var potion=source.get(DataComponents.POTION_CONTENTS);
        if(potion!=null){var original=base.getOrDefault(DataComponents.POTION_CONTENTS,net.minecraft.world.item.alchemy.PotionContents.EMPTY);var effects=new ArrayList<MobEffectInstance>();
            boolean thrown=stack.getItem() instanceof SplashPotionItem||stack.getItem() instanceof LingeringPotionItem;
            for(var effect:potion.customEffects()){
                var id=net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value());
                boolean benefit=!original.customEffects().contains(effect)&&NexusAbilityMetrics.potion(id,effect.getAmplifier())*(thrown?-1:1)>0;
                effects.add(benefit?new MobEffectInstance(effect.getEffect(),effect.isInfiniteDuration()?effect.getDuration():Math.max(1,integer(effect.getDuration()*scale)),integer(effect.getAmplifier()*scale),effect.isAmbient(),effect.isVisible(),effect.showIcon()):effect);
            }
            stack.set(DataComponents.POTION_CONTENTS,new net.minecraft.world.item.alchemy.PotionContents(potion.potion(),potion.customColor(),List.copyOf(effects),potion.customName()));
        }
        var sourceData=source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        var marker=sourceData.getCompoundOrEmpty(MARKER);
        if(!sourceData.getCompoundOrEmpty(ACTION).isEmpty())CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{var data=tag.getCompoundOrEmpty(MARKER).copy();data.putDouble("action_scale",marker.getDoubleOr("action_scale",1)*scale);tag.put(MARKER,data);});
    }
}
