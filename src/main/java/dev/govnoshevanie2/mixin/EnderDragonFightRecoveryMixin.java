package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndFightRecovery;
import dev.govnoshevanie2.EndDragonRebirth;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnderDragonFight.class)
public abstract class EnderDragonFightRecoveryMixin {
    @Shadow private ServerLevel level;

    @Inject(method = "setDragonKilled", at = @At("TAIL"))
    private void govnoshevanie2$cancelCrystalRespawns(EnderDragon dragon, CallbackInfo ci) {
        EndFightRecovery.dragonDefeated(level, (EnderDragonFight) (Object) this);
        EndDragonRebirth.dragonDefeated(level, (EnderDragonFight) (Object) this, dragon);
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Ljava/util/Collection;isEmpty()Z"))
    private boolean govnoshevanie2$keepAutomaticRitualTicking(boolean empty) {
        return empty && !EndDragonRebirth.keepsArenaActive(level);
    }
}
