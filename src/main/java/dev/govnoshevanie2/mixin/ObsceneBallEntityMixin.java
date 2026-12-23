package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Content;
import dev.govnoshevanie2.ObsceneBallItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Detects resolved vanilla item movement collisions without a world/entity scan. */
@Mixin(ItemEntity.class)
public abstract class ObsceneBallEntityMixin {
    @org.spongepowered.asm.mixin.Shadow private int pickupDelay;
    @Unique private Vec3 govnoshevanie2$incomingVelocity;
    @Unique private Vec3 govnoshevanie2$positionBeforeMove;
    @Unique private Vec3 govnoshevanie2$blockedAxes;

    @Inject(method={"<init>(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)V",
            "<init>(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;DDD)V"},at=@At("RETURN"))
    private void govnoshevanie2$placeInWaterloggedFreeSpace(CallbackInfo ci){
        ObsceneBallItem.prepareWaterloggedSpawn((ItemEntity)(Object)this);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$clearMoveCapture(CallbackInfo ci) {
        ItemEntity entity = (ItemEntity)(Object)this;
        if(entity.tickCount<=1)ObsceneBallItem.prepareWaterloggedSpawn(entity);
        govnoshevanie2$incomingVelocity = null;
        govnoshevanie2$positionBeforeMove = null;
        govnoshevanie2$blockedAxes = null;
        if (entity.getItem().is(Content.DRILLING_SUSPENSION)) {
            int age = entity.getAge();
            if (entity.level() instanceof ServerLevel && pickupDelay == 32_767
                    && (age == 5_999 || age == -32_768)) {
                entity.discard();
                ci.cancel();
                return;
            }
            entity.setUnlimitedLifetime();
        } else if (ObsceneBallItem.shouldConvertExpiredOrb(entity)) {
            int count = entity.getItem().getCount();
            entity.setItem(new ItemStack(Content.DRILLING_SUSPENSION, count));
            entity.setUnlimitedLifetime();
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            shift = At.Shift.BEFORE))
    private void govnoshevanie2$captureMove(CallbackInfo ci) {
        ItemEntity entity = (ItemEntity)(Object)this;
        if (!(entity.getItem().getItem() instanceof ObsceneBallItem)) return;
        govnoshevanie2$incomingVelocity = entity.getDeltaMovement();
        govnoshevanie2$positionBeforeMove = entity.position();
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            shift = At.Shift.AFTER))
    private void govnoshevanie2$handleMoveResult(CallbackInfo ci) {
        ItemEntity entity = (ItemEntity)(Object)this;
        Vec3 incoming = govnoshevanie2$incomingVelocity;
        Vec3 origin = govnoshevanie2$positionBeforeMove;
        if (incoming == null || origin == null || entity.isRemoved()) return;

        Vec3 moved = entity.position().subtract(origin);
        double epsilon = 1.0E-6;
        Vec3 blocked = new Vec3(
                Math.abs(moved.x - incoming.x) > epsilon ? Math.signum(incoming.x) : 0.0,
                Math.abs(moved.y - incoming.y) > epsilon ? Math.signum(incoming.y) : 0.0,
                Math.abs(moved.z - incoming.z) > epsilon ? Math.signum(incoming.z) : 0.0);
        govnoshevanie2$blockedAxes = blocked;
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void govnoshevanie2$applyImpactAfterVanillaPhysics(CallbackInfo ci) {
        ItemEntity entity = (ItemEntity)(Object)this;
        Vec3 incoming = govnoshevanie2$incomingVelocity;
        Vec3 blocked = govnoshevanie2$blockedAxes;
        Vec3 origin = govnoshevanie2$positionBeforeMove;
        govnoshevanie2$incomingVelocity = null;
        govnoshevanie2$positionBeforeMove = null;
        govnoshevanie2$blockedAxes = null;
        if (incoming != null && blocked != null && origin != null && !entity.isRemoved()) {
            ObsceneBallItem.handleImpact(entity, incoming, blocked, origin);
        }
    }

    @Inject(method = "ignoreExplosion", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$ignoreAllExplosions(net.minecraft.world.level.Explosion explosion,
                                                     CallbackInfoReturnable<Boolean> cir) {
        ItemEntity entity = (ItemEntity)(Object)this;
        if (entity.getItem().getItem() instanceof ObsceneBallItem
                || entity.getItem().is(Content.DRILLING_SUSPENSION)) cir.setReturnValue(true);
    }

    @Inject(method = "fireImmune", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$suspensionFireImmunity(CallbackInfoReturnable<Boolean> cir) {
        ItemEntity entity = (ItemEntity)(Object)this;
        if (entity.getItem().is(Content.DRILLING_SUSPENSION)) cir.setReturnValue(true);
    }

    @Inject(method = "hurtClient", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$suspensionClientImmunity(
            net.minecraft.world.damagesource.DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        ItemEntity entity = (ItemEntity)(Object)this;
        if (entity.getItem().is(Content.DRILLING_SUSPENSION)) cir.setReturnValue(false);
    }

    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$suspensionServerImmunity(ServerLevel level,
            net.minecraft.world.damagesource.DamageSource source, float amount,
            CallbackInfoReturnable<Boolean> cir) {
        ItemEntity entity = (ItemEntity)(Object)this;
        if (entity.getItem().is(Content.DRILLING_SUSPENSION)) cir.setReturnValue(false);
    }
}
