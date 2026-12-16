package dev.govnoshevanie2.mixin;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Map;
import java.util.HashMap;

/** Ordinary deadlines stay native; only overflowing positive deadlines use modular elapsed ticks. */
@Mixin(ItemCooldowns.class)
abstract class NexusCooldownOverflowMixin {
    @Shadow @Final private Map<Identifier, ?> cooldowns;
    @Shadow private int tickCount;
    @Shadow public abstract Identifier getCooldownGroup(ItemStack stack);
    @Shadow protected abstract void onCooldownStarted(Identifier group, int ticks);
    @Shadow protected abstract void onCooldownEnded(Identifier group);
    // Two primitive values per exceptional entry: native starting tick and positive int duration.
    @Unique private Map<Identifier, long[]> gv2$overflow;

    @Inject(method = "addCooldown(Lnet/minecraft/resources/Identifier;I)V", at = @At("HEAD"), cancellable = true)
    private void gv2$retainOverflowingDeadline(Identifier group, int ticks, CallbackInfo ci) {
        if (gv2$overflow != null) gv2$overflow.remove(group);
        long deadline = (long) tickCount + ticks;
        if (ticks <= 0 || deadline <= Integer.MAX_VALUE && deadline >= Integer.MIN_VALUE) return;
        cooldowns.remove(group);
        if (gv2$overflow == null) gv2$overflow = new HashMap<>();
        gv2$overflow.put(group, new long[]{tickCount, ticks});
        onCooldownStarted(group, ticks);
        ci.cancel();
    }

    @Inject(method = "getCooldownPercent", at = @At("HEAD"), cancellable = true)
    private void gv2$overflowPercent(ItemStack stack, float partialTick, CallbackInfoReturnable<Float> cir) {
        if (gv2$overflow == null) return;
        var state = gv2$overflow.get(getCooldownGroup(stack));
        if (state == null) return;
        long elapsed = Integer.toUnsignedLong(tickCount - (int) state[0]);
        double remaining = state[1] - elapsed - (double) partialTick;
        cir.setReturnValue((float) Math.max(0, Math.min(1, remaining / state[1])));
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void gv2$expireOverflowingDeadlines(CallbackInfo ci) {
        if (gv2$overflow == null) return;
        var iterator = gv2$overflow.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var state = entry.getValue();
            if (Integer.toUnsignedLong(tickCount - (int) state[0]) >= state[1]) {
                iterator.remove();
                onCooldownEnded(entry.getKey());
            }
        }
        if (gv2$overflow.isEmpty()) gv2$overflow = null;
    }

    @Inject(method = "removeCooldown", at = @At("HEAD"))
    private void gv2$removeOverflowingDeadline(Identifier group, CallbackInfo ci) {
        if (gv2$overflow != null) {
            gv2$overflow.remove(group);
            if (gv2$overflow.isEmpty()) gv2$overflow = null;
        }
    }
}
