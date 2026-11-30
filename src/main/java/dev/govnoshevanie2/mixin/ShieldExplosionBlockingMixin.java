package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.Content;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla shields bypass explosions; steel shields bypass all the same types except explosions. */
@Mixin(LivingEntity.class)
abstract class ShieldExplosionBlockingMixin {
    @ModifyExpressionValue(method = "applyItemBlocking", at = @At(value = "INVOKE",
            target = "Ljava/util/Optional;orElse(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object govnoshevanie2$preserveShieldExplosionRule(Object bypassed,
            @Local ItemStack blockingItem, @Local(argsOnly = true) DamageSource source) {
        if (!source.is(DamageTypeTags.IS_EXPLOSION)) return bypassed;
        if (blockingItem.is(Items.SHIELD)) return Boolean.TRUE;
        if (blockingItem.is(Content.STEEL_EQUIPMENT.get("steel_shield"))) return Boolean.FALSE;
        return bypassed;
    }
}
