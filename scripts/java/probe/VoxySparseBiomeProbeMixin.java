package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.VoxySparseBiomeEvidence;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.color.block.BlockTintSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Inserts one unused biome ID slot into the real Voxy bake path in the visual fixture. */
@Mixin(targets = "me.cortex.voxy.client.core.model.ModelFactory", remap = false)
abstract class VoxySparseBiomeProbeMixin {
    @Shadow @Final private List<Biome> biomes;
    @Unique private boolean govnoshevanie2$seeded;
    @Unique private boolean govnoshevanie2$seededBake;

    @Invoker("getTintSources")
    private static List<BlockTintSource> govnoshevanie2$getTintSources(BlockState state) {
        throw new AssertionError();
    }

    @Invoker("captureColourConstant")
    private static int govnoshevanie2$captureColourConstant(List<BlockTintSource> sources,
                                                             BlockState state, Biome biome) {
        throw new AssertionError();
    }

    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "processTextureBakeResult",
            at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private BlockState govnoshevanie2$seedSparseBiome(BlockState state) {
        govnoshevanie2$seededBake = false;
        if (govnoshevanie2$seeded || !state.is(Blocks.GRASS_BLOCK)) return state;
        govnoshevanie2$seededBake = true;
        govnoshevanie2$seeded = true;
        biomes.add(null);
        VoxySparseBiomeEvidence.seeded.incrementAndGet();
        try {
            govnoshevanie2$captureColourConstant(
                    govnoshevanie2$getTintSources(state), state, null);
        } catch (NullPointerException expected) {
            VoxySparseBiomeEvidence.negativeControlNpes.incrementAndGet();
        }
        return state;
    }

    @Inject(method = "processTextureBakeResult", at = @At("RETURN"), remap = false)
    private void govnoshevanie2$recordCompletedBake(CallbackInfoReturnable<Object> callback) {
        if (govnoshevanie2$seededBake) VoxySparseBiomeEvidence.completed.incrementAndGet();
    }
}
