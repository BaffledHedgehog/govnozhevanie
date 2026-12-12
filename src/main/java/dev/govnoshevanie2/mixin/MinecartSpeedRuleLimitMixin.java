package dev.govnoshevanie2.mixin;

import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(GameRules.class)
abstract class MinecartSpeedRuleLimitMixin {
    @ModifyArgs(method = "<clinit>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/gamerules/GameRules;registerInteger(Ljava/lang/String;Lnet/minecraft/world/level/gamerules/GameRuleCategory;IIILnet/minecraft/world/flag/FeatureFlagSet;)Lnet/minecraft/world/level/gamerules/GameRule;"))
    private static void gv2$raiseMinecartSpeedLimit(Args args) {
        if ("max_minecart_speed".equals(args.get(0))) args.set(4, 100_000_000);
    }
}
