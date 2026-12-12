package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Inverman;
import dev.govnoshevanie2.Content;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EntityReference;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Invermen never teleport themselves; their attacks reposition players instead. */
@Mixin(Enderman.class)
abstract class EndermanInvermanMixin {
    @Shadow @Final private static EntityDataAccessor<Boolean> DATA_CREEPY;

    // The client sees an interaction carrier, so it cannot produce Enderman's
    // local stare sound. Trigger the same native cooldown from the server.
    @Inject(method="onSyncedDataUpdated",at=@At("TAIL"))
    private void gv2$invertedStare(EntityDataAccessor<?> key,CallbackInfo ci) {
        Enderman enderman=(Enderman)(Object)this;
        if(key==DATA_CREEPY && enderman.isCreepy() && enderman.hasBeenStaredAt()
                && enderman.level() instanceof ServerLevel && Inverman.isInverman(enderman))
            enderman.playStareSound();
    }

    @WrapOperation(method="playStareSound",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;playLocalSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V"))
    private void gv2$starePacket(Level level,double x,double y,double z,SoundEvent sound,SoundSource source,
                                 float volume,float pitch,boolean distanceDelay,Operation<Void> original) {
        if(level instanceof ServerLevel server && Inverman.isInverman((Enderman)(Object)this))
            server.playSound(null,x,y,z,Content.INVERMAN_STARE,source,volume,pitch);
        else original.call(level,x,y,z,sound,source,volume,pitch,distanceDelay);
    }

    @Inject(method = "aiStep", at = @At("TAIL"))
    private void gv2$combat(CallbackInfo ci) {
        Inverman.tick((Enderman) (Object) this);
    }

    @Inject(method = {"teleport()Z", "teleport(DDD)Z"}, at = @At("HEAD"), cancellable = true)
    private void gv2$preventSelfTeleport(CallbackInfoReturnable<Boolean> cir) {
        if (Inverman.isInverman((Enderman) (Object) this)) cir.setReturnValue(false);
    }

    @ModifyVariable(method = "setTarget", at = @At("HEAD"), argsOnly = true)
    private LivingEntity gv2$retainTarget(LivingEntity requested) {
        return Inverman.filterTarget((Enderman) (Object) this, requested);
    }

    @ModifyVariable(method = "setPersistentAngerTarget", at = @At("HEAD"), argsOnly = true)
    private EntityReference<LivingEntity> gv2$retainAnger(EntityReference<LivingEntity> requested) {
        return Inverman.retainAnger((Enderman) (Object) this, requested);
    }
}
