package dev.govnoshevanie2.voxycompat.mixin;

import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Supplies Voxy's fallback biome for unregistered biome ID slots during model baking. */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.model.ModelFactory", remap = false)
abstract class VoxyBiomeTintMixin {
    @Shadow @Final private Biome DEFAULT_BIOME;

    @ModifyArg(
            method = "processTextureBakeResult",
            at = @At(value = "INVOKE", target = "Lme/cortex/voxy/client/core/model/ModelFactory;captureColourConstant(Ljava/util/List;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/biome/Biome;)I", remap = false),
            index = 2,
            require = 2,
            allow = 2,
            remap = false)
    private Biome govnoshevanie2$useFallbackForMissingBiome(Biome biome) {
        return biome == null ? DEFAULT_BIOME : biome;
    }
}
