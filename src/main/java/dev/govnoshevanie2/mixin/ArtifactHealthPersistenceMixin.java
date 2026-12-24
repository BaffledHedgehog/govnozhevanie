package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ArtifactBags;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class ArtifactHealthPersistenceMixin {
    @Inject(method="readAdditionalSaveData",at=@At("TAIL"))
    private void gv2$rememberLoadedHealth(ValueInput input,CallbackInfo callback){
        ArtifactBags.loadedHealth((ServerPlayer)(Object)this,input.getFloatOr("Health",20));
    }
}
