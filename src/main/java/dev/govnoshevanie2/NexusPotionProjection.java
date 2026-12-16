package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.NexusPotionEffectAccess;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.ItemLore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Reversible item presentation: full potion data stays in Polymer's server payload. */
public final class NexusPotionProjection {
    public static final int WIRE_EFFECT_PREVIEW=64;
    private NexusPotionProjection() {}

    public static void initialize() {
        PolymerItemUtils.CONTEXT_ITEM_CHECK.register((stack,context)->needsProjection(stack));
        // Polymer captures the original stack and its tooltip before this event.
        PolymerItemUtils.ITEM_MODIFICATION_EVENT.register((original,client,context)->{
            var potion=original.get(DataComponents.POTION_CONTENTS);
            if(!needsProjection(potion))return client;
            client.set(DataComponents.POTION_CONTENTS,preview(potion));
            fullLevels(client,potion);
            return client;
        });
    }

    public static boolean needsProjection(ItemInstance stack){return needsProjection(stack.get(DataComponents.POTION_CONTENTS));}
    public static boolean needsProjection(PotionContents potion) {
        if(potion==null)return false;
        if(potion.customEffects().size()>WIRE_EFFECT_PREVIEW)return true;
        for(var effect:potion.customEffects())if(effect.getAmplifier()>255||hidden(effect)!=null)return true;
        return false;
    }
    private static MobEffectInstance hidden(MobEffectInstance effect){return ((NexusPotionEffectAccess)(Object)effect).gv2$hiddenEffect();}

    public static PotionContents preview(PotionContents potion) {
        if(!needsProjection(potion))return potion;
        var effects=new ArrayList<MobEffectInstance>(Math.min(WIRE_EFFECT_PREVIEW,potion.customEffects().size()));
        for(int i=0;i<Math.min(WIRE_EFFECT_PREVIEW,potion.customEffects().size());i++){
            var effect=potion.customEffects().get(i);
            effects.add(new MobEffectInstance(effect.getEffect(),effect.getDuration(),Math.min(255,effect.getAmplifier()),effect.isAmbient(),effect.isVisible(),effect.showIcon()));
        }
        // Explicit color retains the original mixture despite preview level clamping.
        return new PotionContents(potion.potion(),Optional.of(color(potion)),List.copyOf(effects),potion.customName());
    }

    /** Vanilla's int amplifier+1 and channel products overflow for large levels. */
    public static int color(PotionContents potion) {
        if(potion.customColor().isPresent())return potion.customColor().get();
        double red=0,green=0,blue=0,weight=0;
        for(var effect:potion.getAllEffects()){
            if(!effect.isVisible())continue;
            double n=(double)effect.getAmplifier()+1;
            int rgb=effect.getEffect().value().getColor();
            red+=((rgb>>>16)&255)*n;green+=((rgb>>>8)&255)*n;blue+=(rgb&255)*n;weight+=n;
        }
        if(weight==0)return PotionContents.EMPTY.getColor();
        return 0xff000000|((int)(red/weight)<<16)|((int)(green/weight)<<8)|(int)(blue/weight);
    }

    private static void fullLevels(ItemStack client,PotionContents potion) {
        var lore=new ArrayList<>(client.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines());
        int shown=0;
        for(int i=0;i<Math.min(WIRE_EFFECT_PREVIEW,potion.customEffects().size());i++){
            var effect=potion.customEffects().get(i);
            if(effect.getAmplifier()<=255)continue;
            if(lore.size()>=256)break;
            lore.add(Content.description("item.govnoshevanie2.nexus_ability.effect_params",
                    net.minecraft.network.chat.Component.translatable(effect.getDescriptionId()),
                    Long.toString((long)effect.getAmplifier()+1),String.format(Locale.ROOT,"%.3g",effect.getDuration()/20.0),1));
            if(++shown==WIRE_EFFECT_PREVIEW)break;
        }
        client.set(DataComponents.LORE,new ItemLore(lore));
    }
}
