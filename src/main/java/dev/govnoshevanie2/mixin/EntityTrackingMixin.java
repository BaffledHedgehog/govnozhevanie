package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhaseleonZombie;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric ENTITY_LOAD runs after the first pairing and is too late to choose a client entity type. */
@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
public abstract class EntityTrackingMixin {
    @Inject(method = "onTrackingStart(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void govnoshevanie2$prepareTracking(Entity entity, CallbackInfo ci) {
        dev.govnoshevanie2.BedrockZombifiedPiglin.prepareTracking(entity);
        dev.govnoshevanie2.Darkst.prepareTracking(entity);
        dev.govnoshevanie2.Inverman.prepareTracking(entity);
        dev.govnoshevanie2.HellTower.prepareTracking(entity);
        PhaseleonZombie.prepareTracking(entity);
        dev.govnoshevanie2.ResonantCreeper.prepareTracking(entity);
        dev.govnoshevanie2.CrimsonWitherSkeleton.prepareTracking(entity);
        dev.govnoshevanie2.Ronin.prepareTracking(entity);
    }
}
