package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ArtifactMobility;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Edge-triggered extra jump using vanilla input packets; no client mod or keybind. */
public final class ArtifactMobilityMixins {
    private ArtifactMobilityMixins() {}
    @Mixin(ServerGamePacketListenerImpl.class)
    public static abstract class Input {
        @Shadow public ServerPlayer player;
        @Inject(method="handlePlayerInput", at=@At(value="INVOKE", target=
                "Lnet/minecraft/server/level/ServerPlayer;setLastClientInput(Lnet/minecraft/world/entity/player/Input;)V"))
        private void gv2$extraJump(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
            ArtifactMobility.input(player, packet.input().jump(), player.getLastClientInput().jump());
        }
    }
    @Mixin(ServerPlayer.class)
    public static abstract class Tick {
        @Inject(method="doTick", at=@At("TAIL"))
        private void gv2$mobilityTick(CallbackInfo ci) { ArtifactMobility.tick((ServerPlayer)(Object)this); }
    }
    @Mixin(Projectile.class)
    public static abstract class Homing {
        @Inject(method="tick", at=@At("TAIL"))
        private void gv2$homing(CallbackInfo ci) { ArtifactMobility.home((Projectile)(Object)this); }
    }
    @Mixin(Projectile.class)
    public static abstract class Ricochet {
        @Unique private int gv2$ricochets;
        @Unique private int gv2$ricochetAllowance;
        @Unique private boolean gv2$ricochetAllowanceRolled;
        @Inject(method="shoot", at=@At("RETURN"))
        private void gv2$rollRicochetAllowance(double x, double y, double z, float speed, float spread, CallbackInfo ci) {
            if (gv2$ricochetAllowanceRolled) return;
            Projectile projectile = (Projectile)(Object)this;
            if (projectile.getOwner() instanceof net.minecraft.server.level.ServerPlayer) {
                gv2$ricochetAllowanceRolled = true;
                gv2$ricochetAllowance = ArtifactMobility.ricochetAllowance(projectile);
            }
        }
        @WrapOperation(method="hitTargetOrDeflectSelf",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/Projectile;onHit(Lnet/minecraft/world/phys/HitResult;)V"))
        private void gv2$ricochet(Projectile projectile,HitResult result,Operation<Void> original) {
            if(!(result instanceof BlockHitResult hit)){original.call(projectile,result);return;}
            if (!gv2$ricochetAllowanceRolled) {
                if (projectile.getOwner() instanceof net.minecraft.server.level.ServerPlayer) {
                    gv2$ricochetAllowanceRolled = true;
                    gv2$ricochetAllowance = ArtifactMobility.ricochetAllowance(projectile);
                }
            }
            if (ArtifactMobility.ricochet(projectile, hit, gv2$ricochets, gv2$ricochetAllowance)) {
                gv2$ricochets++;
                return;
            }
            original.call(projectile,result);
        }
    }
    @Mixin(AbstractArrow.class)
    public static abstract class ArrowDrag {
        @Inject(method="getAirDrag",at=@At("RETURN"),cancellable=true)
        private void gv2$arrowDrag(CallbackInfoReturnable<Float> cir) {
            cir.setReturnValue(ArtifactMobility.airDrag((AbstractArrow)(Object)this,cir.getReturnValue()));
        }
    }
    @Mixin(Entity.class)
    public static abstract class ProjectilePhysics {
        @Inject(method="getGravity", at=@At("RETURN"), cancellable=true)
        private void gv2$projectileGravity(CallbackInfoReturnable<Double> cir) {
            if ((Object)this instanceof Projectile projectile)
                cir.setReturnValue(ArtifactMobility.gravity(projectile, cir.getReturnValue()));
        }
        @Inject(method="getAirDrag", at=@At("RETURN"), cancellable=true)
        private void gv2$projectileDrag(CallbackInfoReturnable<Float> cir) {
            if ((Object)this instanceof Projectile projectile)
                cir.setReturnValue(ArtifactMobility.airDrag(projectile, cir.getReturnValue()));
        }
    }
    @Mixin(FireworkRocketEntity.class)
    public static abstract class FireworkDuration {
        @Shadow private int lifetime;
        @Unique private boolean gv2$durationApplied;
        @Inject(method="tick", at=@At("HEAD"))
        private void gv2$fireworkDuration(CallbackInfo ci) {
            if (gv2$durationApplied) return;
            gv2$durationApplied = true;
            int bonus = ArtifactMobility.fireworkTicks((FireworkRocketEntity)(Object)this);
            lifetime = (int)Math.min(Integer.MAX_VALUE, (long)lifetime + bonus);
        }
    }
}
