package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Ronin;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Enderman.class)
public abstract class EndermanRoninMixin extends Monster {
    protected EndermanRoninMixin(EntityType<? extends Monster> type, Level level) { super(type, level); }
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void gv2$combat(CallbackInfo ci) {
        if (level() instanceof ServerLevel) Ronin.tick((Enderman) (Object) this);
    }
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void gv2$projectile(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> ci) {
        var entity = (Enderman) (Object) this;
        if(damage>0 && !entity.isInvulnerableTo(level,source))Ronin.provoked(entity,source);
        if (Ronin.isClone(entity)) {
            // Copies have ordinary projectile hitboxes and never perform the native dodge.
            ci.setReturnValue(super.hurtServer(level, source, damage));
        } else if (Ronin.isRonin(entity) && source.is(DamageTypeTags.IS_PROJECTILE)
                && !entity.isInvulnerableTo(level, source) && Ronin.projectile(entity, source)) ci.setReturnValue(false);
    }
    @ModifyVariable(method="setTarget",at=@At("HEAD"),argsOnly=true)
    private net.minecraft.world.entity.LivingEntity gv2$target(net.minecraft.world.entity.LivingEntity target){return Ronin.filterTarget((Enderman)(Object)this,target);}
    @ModifyVariable(method="setPersistentAngerTarget",at=@At("HEAD"),argsOnly=true)
    private net.minecraft.world.entity.EntityReference<net.minecraft.world.entity.LivingEntity> gv2$anger(net.minecraft.world.entity.EntityReference<net.minecraft.world.entity.LivingEntity> target){return Ronin.retainAnger((Enderman)(Object)this,target);}
    @Inject(method = {"teleport()Z", "teleport(DDD)Z"}, at = @At("HEAD"), cancellable = true)
    private void gv2$controlledTeleport(CallbackInfoReturnable<Boolean> ci) {
        if (Ronin.suppressTeleport((Enderman) (Object) this)) ci.setReturnValue(false);
    }
    @Inject(method = "dropCustomDeathLoot", at = @At("HEAD"), cancellable = true)
    private void gv2$noCarriedLoot(ServerLevel level, DamageSource source, boolean playerKill, CallbackInfo ci) {
        if (Ronin.isRonin((Enderman) (Object) this)) ci.cancel();
    }
}
