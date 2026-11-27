package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StoryTrades;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.At.Shift;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Villager.class)
public abstract class StoryTradesMixin {
    @Inject(method = "startTrading", at = @At("HEAD"))
    private void govnoshevanie2$prepareStoryTrades(Player player, CallbackInfo ci) {
        StoryTrades.prepare((Villager) (Object) this, player);
    }

    @Inject(method = "startTrading", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/npc/villager/Villager;updateSpecialPrices(Lnet/minecraft/world/entity/player/Player;)V",
            shift = Shift.AFTER))
    private void govnoshevanie2$keepStoryPricesFixed(Player player, CallbackInfo ci) {
        StoryTrades.resetStoryPrices((Villager) (Object) this);
    }
}
