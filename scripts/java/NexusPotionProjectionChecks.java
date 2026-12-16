package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.BundleContents;
import io.netty.buffer.Unpooled;
import java.util.*;

/** Console-only reversible projection checks; the serial vanilla client proves click hashes. */
public final class NexusPotionProjectionChecks {
    public static ItemStack potion(int amplifier){
        var stack=Items.POTION.getDefaultInstance();
        stack.set(DataComponents.POTION_CONTENTS,new PotionContents(Optional.empty(),Optional.empty(),List.of(new MobEffectInstance(MobEffects.SPEED,1200,amplifier,true,false,true)),Optional.of("gv2projection")));
        return stack;
    }
    public static void run(ServerLevel level,List<String> checks){
        for(int amplifier:new int[]{1000,Integer.MAX_VALUE}){
            var stack=potion(amplifier);var source=stack.get(DataComponents.POTION_CONTENTS);
            var base=level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.POTION).get(net.minecraft.resources.Identifier.withDefaultNamespace("swiftness")).orElseThrow();
            stack.set(DataComponents.POTION_CONTENTS,new PotionContents(Optional.of(base),source.customColor(),source.customEffects(),source.customName()));
            var original=stack.get(DataComponents.POTION_CONTENTS);
            require(NexusPotionProjection.needsProjection(stack),"high potion predicate");
            var wire=PolymerItemUtils.getPolymerItemStack(stack,PacketContext.get(),level.registryAccess());
            var contents=wire.get(DataComponents.POTION_CONTENTS);
            require(contents!=null&&contents.customEffects().getFirst().getAmplifier()==255,"wire amplifier must survive vanilla constructor");
            require(contents.potion().equals(original.potion())&&contents.customName().equals(original.customName()),"base potion/custom name lost");
            var e=contents.customEffects().getFirst();require(e.getDuration()==1200&&e.isAmbient()&&!e.isVisible()&&e.showIcon(),"effect presentation flags/duration changed");
            require(stack.get(DataComponents.POTION_CONTENTS).customEffects().getFirst().getAmplifier()==amplifier,"original mutated");
            var restored=PolymerItemUtils.getRealItemStack(wire,level.registryAccess());
            require(ItemStack.isSameItemSameComponents(stack,restored),"full server potion payload did not reverse");
            var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),level.registryAccess());
            try{PotionContents.STREAM_CODEC.encode(buffer,contents);buffer.readerIndex(0);require(PotionContents.STREAM_CODEC.decode(buffer).equals(contents),"vanilla-compatible component is not wire-idempotent");}finally{buffer.release();}
            var bag=new ItemStack(Content.FIMOZ);bag.set(DataComponents.BUNDLE_CONTENTS,new BundleContents(List.of(ItemStackTemplate.fromNonEmptyStack(stack))));
            var bagWire=PolymerItemUtils.getPolymerItemStack(bag,PacketContext.get(),level.registryAccess());
            var nested=bagWire.get(DataComponents.BUNDLE_CONTENTS).items().getFirst().create();
            require(nested.get(DataComponents.POTION_CONTENTS).customEffects().getFirst().getAmplifier()==255,"nested potion projection");
            require(ItemStack.isSameItemSameComponents(stack,PolymerItemUtils.getRealItemStack(nested,level.registryAccess())),"nested potion reverse payload");
        }
        var one=new MobEffectInstance(MobEffects.SPEED,100,Integer.MAX_VALUE);
        var two=new MobEffectInstance(MobEffects.POISON,100,Integer.MAX_VALUE);
        var mix=new PotionContents(Optional.empty(),Optional.empty(),List.of(one,two),Optional.empty());
        int a=one.getEffect().value().getColor(),b=two.getEffect().value().getColor();
        int expected=0xff000000|(((((a>>>16)&255)+((b>>>16)&255))/2)<<16)|(((((a>>>8)&255)+((b>>>8)&255))/2)<<8)|((a&255)+(b&255))/2;
        require(NexusPotionProjection.color(mix)==expected&&NexusPotionProjection.preview(mix).getColor()==expected,"INT_MAX mixture color overflow");
        var ordinary=new PotionContents(Optional.empty(),Optional.empty(),List.of(new MobEffectInstance(MobEffects.SPEED,100,2),new MobEffectInstance(MobEffects.POISON,100,1)),Optional.empty());
        require(NexusPotionProjection.color(ordinary)==ordinary.getColor(),"ordinary native hue changed");
        var explicit=new PotionContents(Optional.empty(),Optional.of(0x204060),List.of(one),Optional.empty());require(NexusPotionProjection.preview(explicit).getColor()==0x204060,"explicit color changed");
        var longList=new PotionContents(Optional.empty(),Optional.empty(),Collections.nCopies(300,one),Optional.empty());require(NexusPotionProjection.preview(longList).customEffects().size()==64&&longList.customEffects().size()==300,"preview list versus full gameplay data");
        checks.add("potion projection: 1000/INT_MAX amps, native wire-idempotence, reversible flat/Fimoz data, flags, duration, explicit/mixed colors, bounded preview");
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
