package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PlayerCorpses;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerPlayer.class)
abstract class PlayerCorpseDeathMixin {
    @Redirect(method = "die", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/level/ServerPlayer;dropAllDeathLoot(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private void gv2StoreDeathLoot(ServerPlayer player, ServerLevel level, DamageSource source) {
        PlayerCorpses.deathDrops(player, () -> ((CorpseDeathLootAccess) player).gv2DropDeathLoot(level, source));
    }
}
