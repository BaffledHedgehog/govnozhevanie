package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.PhantomMining;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.BedRule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Optional;

@Mixin(ServerPlayer.class)
abstract class PhantomSolarSleepMixin {
    @ModifyVariable(method = "startSleepInBed", at = @At("HEAD"), argsOnly = true)
    private BedRule gv2$preventSolarNightSleep(BedRule rule) {
        var player = (ServerPlayer) (Object) this;
        if (!PhantomMining.solarNight(player.level())) {
            // Solar night ends at tick 12000. Native twilight remains too
            // bright for WHEN_DARK briefly, but this interrupted day must
            // become sleepable immediately, before the Sun returns at midnight.
            if (rule.canSleep() == BedRule.Rule.WHEN_DARK && PhantomMining.sunHidden(player.level()))
                return new BedRule(BedRule.Rule.ALWAYS, rule.canSetSpawn(), rule.destroyOnUse(),
                        rule.destroyOnLeave(), rule.errorMessage());
            return rule;
        }
        // Native ServerPlayer validates the bed and saves its respawn point
        // before reporting this rule's sleep failure. Never cancel bed use.
        return new BedRule(BedRule.Rule.NEVER, rule.canSetSpawn(), rule.destroyOnUse(),
                rule.destroyOnLeave(), Optional.of(Component.translatable("message.govnoshevanie2.not_tired")));
    }

    @Mixin(ServerLevel.class)
    static abstract class NightSkip {
        @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target =
                "Lnet/minecraft/server/players/SleepStatus;areEnoughDeepSleeping(ILjava/util/List;)Z"))
        private boolean gv2$keepSolarNight(boolean enoughSleeping) {
            // Includes sleepers who entered bed in a thunderstorm before the
            // Sun broke; denying new bed entries alone cannot protect them.
            return enoughSleeping && !PhantomMining.solarNight((ServerLevel) (Object) this);
        }
    }
}
