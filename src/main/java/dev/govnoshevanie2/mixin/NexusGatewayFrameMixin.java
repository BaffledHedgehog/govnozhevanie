package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.NexusGateways;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.feature.EndGatewayFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Includes native features sampled into Nexus biomes and any native runtime gateway placement. */
@Mixin(EndGatewayFeature.class)
abstract class NexusGatewayFrameMixin {
    @ModifyExpressionValue(method = "place", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/block/Blocks;BEDROCK:Lnet/minecraft/world/level/block/Block;"), expect = 2)
    private Block gv2$skyGatewayFrame(Block original, @Local(argsOnly = true) WorldGenLevel level) {
        return NexusGateways.nativeFrameBlock(original, level);
    }
}
