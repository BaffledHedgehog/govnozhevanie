package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PlayerCorpses;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
abstract class CorpseDropCaptureMixin {
    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void gv2CaptureCorpseItems(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        if (PlayerCorpses.captureDrop(entity)) callback.setReturnValue(false);
    }
}

@Mixin(ExperienceOrb.class)
abstract class CorpseExperienceCaptureMixin {
    @Inject(method = "award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V",
            at = @At("HEAD"), cancellable = true)
    private static void gv2CaptureCorpseExperience(ServerLevel level, Vec3 position, int amount, CallbackInfo callback) {
        if (PlayerCorpses.captureExperience(level, amount)) callback.cancel();
    }
}
