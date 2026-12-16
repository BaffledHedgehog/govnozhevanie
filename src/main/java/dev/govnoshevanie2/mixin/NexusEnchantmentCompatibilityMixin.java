package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Govnoshevanie2;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Registry snapshots retain values but replace holders; generated exclusions follow keys. */
@Mixin(Enchantment.class)
public abstract class NexusEnchantmentCompatibilityMixin {
    @Inject(method="areCompatible",at=@At("HEAD"),cancellable=true)
    private static void gv2$generatedExclusionKeys(Holder<Enchantment> first,Holder<Enchantment> second,CallbackInfoReturnable<Boolean> cir){
        var a=first.unwrapKey();var b=second.unwrapKey();
        if(a.isEmpty()||b.isEmpty()||!generated(a.get().identifier())&&!generated(b.get().identifier()))return;
        if(a.get().equals(b.get())
                ||first.value().exclusiveSet().stream().anyMatch(holder->holder.is(b.get()))
                ||second.value().exclusiveSet().stream().anyMatch(holder->holder.is(a.get())))cir.setReturnValue(false);
    }
    @Unique private static boolean generated(Identifier id){return id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("nexus/")&&id.getPath().contains("/enchantment/");}
}
