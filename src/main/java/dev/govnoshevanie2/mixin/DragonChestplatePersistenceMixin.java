package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.DragonChestplate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class DragonChestplatePersistenceMixin {
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void govnoshevanie2$saveDragonChestplateState(ValueOutput output, CallbackInfo ci) {
        DragonChestplate.writePlayerData((ServerPlayer) (Object) this, output);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void govnoshevanie2$loadDragonChestplateState(ValueInput input, CallbackInfo ci) {
        DragonChestplate.readPlayerData((ServerPlayer) (Object) this, input);
    }
}
