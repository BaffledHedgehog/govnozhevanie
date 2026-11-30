package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(EnderDragon.class)
abstract class EnderDragonMechanicsMixin {
    @Redirect(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getDragonFight()Lnet/minecraft/world/level/dimension/end/EnderDragonFight;"))
    private EnderDragonFight gv2$neverBindPhantoms(ServerLevel level) {
        return EndDragonMechanics.isPhantom((EnderDragon)(Object)this) ? null : level.getDragonFight();
    }
    @Inject(method = "setDragonFight", at = @At("HEAD"), cancellable = true)
    private void gv2$rejectPhantomFight(EnderDragonFight fight, CallbackInfo ci) {
        if (fight != null && EndDragonMechanics.isPhantom((EnderDragon)(Object)this)) ci.cancel();
    }
    @Inject(method = "aiStep", at = @At("HEAD"), cancellable = true)
    private void gv2$attacks(CallbackInfo ci) {
        var dragon = (EnderDragon)(Object)this;
        EndDragonMechanics.beforeTick(dragon);
        if (dragon.isRemoved()) ci.cancel();
    }
    @Inject(method = {"checkCrystals", "onCrystalDestroyed"}, at = @At("HEAD"), cancellable = true)
    private void gv2$noPhantomCrystals(CallbackInfo ci) {
        if (EndDragonMechanics.isPhantom((EnderDragon)(Object)this)) ci.cancel();
    }
    @Inject(method = "handleKillingBlow", at = @At("HEAD"), cancellable = true)
    private void gv2$instantPhantomDeath(CallbackInfo ci) {
        var dragon = (EnderDragon)(Object)this;
        if (EndDragonMechanics.isPhantom(dragon)) { dragon.discard(); ci.cancel(); }
    }
    @ModifyVariable(method = {"knockBack", "hurt(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;)V"},
            at = @At("HEAD"), argsOnly = true)
    private List<Entity> gv2$spareDragonMites(List<Entity> contacts) {
        return EndDragonMechanics.dragonContacts(contacts);
    }
}
