package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityTriggers;
import net.minecraft.server.level.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import java.util.Set;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class NexusAbilityServerPlayerMixin {
    @Inject(method = "crit", at = @At("HEAD"))
    private void gv2$critical(Entity target, CallbackInfo ci) {
        NexusAbilityTriggers.fire("critical_hit", (ServerPlayer)(Object)this, target, target.position(), null);
    }
    @Inject(method = "magicCrit", at = @At("HEAD"))
    private void gv2$enchantmentHit(Entity target, CallbackInfo ci) {
        NexusAbilityTriggers.fire("enchantment_hit", (ServerPlayer)(Object)this, target, target.position(), null);
    }
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FFZ)Z", at = @At("RETURN"))
    private void gv2$teleport(ServerLevel level, double x, double y, double z, Set<Relative> flags, float yaw, float pitch, boolean camera, CallbackInfoReturnable<Boolean> cir) {
        ServerPlayer self = (ServerPlayer)(Object)this;
        if (cir.getReturnValue()) NexusAbilityTriggers.fire("teleport", self, null, self.position(), null);
    }
    @Unique private ResourceKey<Level> gv2$oldDimension;
    @Unique private boolean gv2$dimensionPending;
    @Inject(method = "setServerLevel", at = @At("HEAD"))
    private void gv2$beforeDimension(ServerLevel level, CallbackInfo ci) { gv2$oldDimension = ((ServerPlayer)(Object)this).level().dimension(); }
    @Inject(method = "setServerLevel", at = @At("TAIL"))
    private void gv2$dimension(ServerLevel level, CallbackInfo ci) {
        gv2$dimensionPending |= gv2$oldDimension != level.dimension();
    }
    @Inject(method = "tick", at = @At("TAIL"))
    private void gv2$dimensionAtDestination(CallbackInfo ci) {
        if (!gv2$dimensionPending) return;
        gv2$dimensionPending = false;
        ServerPlayer self = (ServerPlayer)(Object)this;
        NexusAbilityTriggers.fire("dimension_change", self, null, self.position(), null);
    }
}
