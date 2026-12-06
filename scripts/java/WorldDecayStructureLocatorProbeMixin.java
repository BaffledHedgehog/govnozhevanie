package dev.govnoshevanie2.probe.mixin;

import com.mojang.datafixers.util.Pair;
import dev.govnoshevanie2.WorldDecayStructureProbe;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes the native locator path observable without loading/generating a chunk. */
@Mixin(targets = "net.minecraft.world.level.chunk.ChunkGenerator")
public abstract class WorldDecayStructureLocatorProbeMixin {
    @Inject(method = "getStructureGeneratingAt", at = @At("HEAD"), cancellable = true)
    private static void gv2$recordAddedCandidate(
            Set<Holder<Structure>> structures,
            LevelReader level,
            StructureManager manager,
            boolean skipKnown,
            StructurePlacement placement,
            ChunkPos candidate,
            CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        if (!WorldDecayStructureProbe.armedFor(candidate)) return;
        if (!(level instanceof ServerLevel serverLevel) || structures.isEmpty()) return;
        WorldDecayStructureProbe.recordLocatorHit();
        Holder<Structure> structure = WorldDecayStructureProbe.expectedStructure();
        cir.setReturnValue(Pair.of(placement.getLocatePos(candidate), structure));
    }
}
