package dev.govnoshevanie2.mixin;

import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ItemEnchantments.class)
public abstract class ItemEnchantmentsLevelCodecMixin {
    @Shadow @Final private it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<Holder<Enchantment>> enchantments;
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method="getLevel",at=@At("HEAD"),argsOnly=true)
    private Holder<Enchantment> nexus$reference(Holder<Enchantment> requested){return dev.govnoshevanie2.NexusEnchantments.canonical(enchantments,requested);}

    @SuppressWarnings("unchecked")
    @ModifyArg(method="addToTooltip",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/objects/Object2IntOpenHashMap;getInt(Ljava/lang/Object;)I"),index=0)
    private Object nexus$tooltipReference(Object requested){return nexus$reference((Holder<Enchantment>)requested);}

    @Redirect(method="addToTooltip",at=@At(value="INVOKE",target="Lnet/minecraft/core/HolderSet;contains(Lnet/minecraft/core/Holder;)Z"))
    private boolean nexus$tooltipOrderContains(HolderSet<Enchantment> order,Holder<Enchantment> enchantment){
        var key=enchantment.unwrapKey();
        return key.isPresent()?order.stream().anyMatch(holder->holder.is(key.get())):order.contains(enchantment);
    }
    @Shadow @Final @Mutable private static StreamCodec<RegistryFriendlyByteBuf, ItemEnchantments> STREAM_CODEC;

    @ModifyConstant(method = "<clinit>", constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 255))
    private static int govnoshevanie2$unboundStoredLevel(int max) { return Integer.MAX_VALUE; }

    @ModifyConstant(method = "<init>", constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 255))
    private int govnoshevanie2$allowStoredHighLevels(int max) { return Integer.MAX_VALUE; }

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void govnoshevanie2$clampVanillaWireValues(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        StreamCodec<RegistryFriendlyByteBuf, ItemEnchantments> nativeCodec = STREAM_CODEC;
        STREAM_CODEC = StreamCodec.of((buffer, value) -> nativeCodec.encode(buffer, wireView(value)), nativeCodec::decode);
    }

    @Unique
    private static ItemEnchantments wireView(ItemEnchantments value) {
        boolean needsClamp = false;
        for (Holder<Enchantment> enchantment : value.keySet()) {
            if (value.getLevel(enchantment) > 255) {
                needsClamp = true;
                break;
            }
        }
        if (!needsClamp) return value;
        ItemEnchantments.Mutable copy = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (Holder<Enchantment> enchantment : value.keySet()) {
            copy.set(enchantment, Math.min(255, value.getLevel(enchantment)));
        }
        return copy.toImmutable();
    }
}
