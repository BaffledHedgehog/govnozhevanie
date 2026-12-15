package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.WorldDecayStructures;
import dev.govnoshevanie2.NexusStrongholds;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import com.mojang.datafixers.util.Pair;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import java.util.List;
import java.util.Set;

public final class WorldDecayStructuresMixin {
    private WorldDecayStructuresMixin() {}

    /** Attach a dimension-specific immutable context before ChunkMap publishes its generator state. */
    @Mixin(ChunkMap.class)
    public static abstract class AttachStateContext {
        @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target =
                "Lnet/minecraft/world/level/chunk/ChunkGenerator;createState(Lnet/minecraft/core/HolderLookup;Lnet/minecraft/world/level/levelgen/RandomState;J)Lnet/minecraft/world/level/chunk/ChunkGeneratorStructureState;"))
        private ChunkGeneratorStructureState gv2$attachContext(
                ChunkGeneratorStructureState state,
                @Local(argsOnly = true) ServerLevel level) {
            return WorldDecayStructures.attach(state, level);
        }
    }

    /** Per-generator-state context is assigned once before publication, then read-only across worker threads. */
    @Mixin(ChunkGeneratorStructureState.class)
    public static abstract class StateContext implements WorldDecayStructures.StateData {
        @Unique private volatile WorldDecayStructures.Context gv2$context;

        @Override
        public WorldDecayStructures.Context gv2$context() {
            return gv2$context;
        }

        @Override
        public void gv2$setContext(WorldDecayStructures.Context context) {
            if (gv2$context != null) throw new IllegalStateException("Structure state context already initialized");
            gv2$context = context;
        }

        @Override
        @Accessor("concentricRingsSeed")
        public abstract long gv2$concentricRingsSeed();

        @Override
        @Accessor("biomeSource")
        public abstract net.minecraft.world.level.biome.BiomeSource gv2$biomeSource();

        @Override
        @Accessor("randomState")
        public abstract net.minecraft.world.level.levelgen.RandomState gv2$randomState();

    }

    /** Lazy outer-ring membership is shared by generation and the native locate path. */
    @Mixin(ConcentricRingsStructurePlacement.class)
    public static abstract class ConcentricRingMembership {
        @ModifyReturnValue(method = "isPlacementChunk", at = @At("RETURN"))
        private boolean gv2$includeOuterRings(boolean original,
                                               @Local(argsOnly = true) ChunkGeneratorStructureState state,
                                               @Local(argsOnly = true, ordinal = 0) int x,
                                               @Local(argsOnly = true, ordinal = 1) int z) {
            return original || NexusStrongholds.containsOuterCandidate(state,
                    (ConcentricRingsStructurePlacement) (Object) this, x, z);
        }
    }

    @Mixin(ChunkGenerator.class)
    public interface StructureLocatorInvoker {
        @Invoker("getStructureGeneratingAt")
        static Pair<BlockPos, Holder<Structure>> gv2$getStructureGeneratingAt(
                Set<Holder<Structure>> structures, LevelReader level, StructureManager manager,
                boolean skipKnown, StructurePlacement placement, ChunkPos candidate) {
            throw new AssertionError();
        }
    }

    /** The native /locate scan calls the potential-chunk method directly and skips isStructureChunk. */
    @Mixin(ChunkGenerator.class)
    public static abstract class StructureLocator {
        @Redirect(method = "getNearestGeneratedStructure(Ljava/util/Set;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/level/levelgen/structure/placement/ConcentricRingsStructurePlacement;)Lcom/mojang/datafixers/util/Pair;",
                at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkGeneratorStructureState;getRingPositionsFor(Lnet/minecraft/world/level/levelgen/structure/placement/ConcentricRingsStructurePlacement;)Ljava/util/List;"))
        private List<ChunkPos> gv2$includeLazyOuterRings(
                ChunkGeneratorStructureState state,
                ConcentricRingsStructurePlacement placement,
                @Local(argsOnly = true) BlockPos from) {
            return NexusStrongholds.candidatesNear(state, placement, from, state.getRingPositionsFor(placement));
        }

        @Redirect(method = "getNearestGeneratedStructure(Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/level/StructureManager;IIIZJLnet/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement;)Lcom/mojang/datafixers/util/Pair;",
                at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkGenerator;getStructureGeneratingAt(Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/level/StructureManager;ZLnet/minecraft/world/level/levelgen/structure/placement/StructurePlacement;Lnet/minecraft/world/level/ChunkPos;)Lcom/mojang/datafixers/util/Pair;"))
        private static Pair<BlockPos, Holder<Structure>> gv2$searchExpandedCandidates(
                Set<Holder<Structure>> structures, LevelReader level, StructureManager manager,
                boolean skipKnown, StructurePlacement placement, ChunkPos vanillaCandidate,
                @Local(argsOnly=true,ordinal=0) int fromX,@Local(argsOnly=true,ordinal=1) int fromZ) {
            if (!(placement instanceof RandomSpreadStructurePlacement spread)
                    || !(level instanceof ServerLevel serverLevel)) {
                return StructureLocatorInvoker.gv2$getStructureGeneratingAt(
                        structures, level, manager, skipKnown, placement, vanillaCandidate);
            }
            ChunkGeneratorStructureState state = serverLevel.getChunkSource().getGeneratorState();
            int gridX = Math.floorDiv(vanillaCandidate.x(), spread.spacing());
            int gridZ = Math.floorDiv(vanillaCandidate.z(), spread.spacing());
            List<ChunkPos> candidates = new java.util.ArrayList<>(WorldDecayStructures.candidatesForCell(spread, state, gridX, gridZ));
            candidates.sort(java.util.Comparator.comparingLong(candidate->{
                long dx=(long)candidate.x()-fromX,dz=(long)candidate.z()-fromZ;return dx*dx+dz*dz;
            }));
            for (int i = 0; i < candidates.size(); i++) {
                ChunkPos candidate = candidates.get(i);
                // Preserve lookup of existing vanilla starts; apply current placement checks to added sites.
                if (!candidate.equals(vanillaCandidate) && !spread.isStructureChunk(state, candidate.x(), candidate.z())) continue;
                Pair<BlockPos, Holder<Structure>> found = StructureLocatorInvoker.gv2$getStructureGeneratingAt(
                        structures, level, manager, skipKnown, placement, candidate);
                if (found != null) return found;
            }
            return null;
        }
    }

    @Mixin(AbstractSpreadingStructurePlacement.class)
    public interface PlacementSaltAccess extends WorldDecayStructures.PlacementAccess {
        @Override
        @Invoker("salt")
        int gv2$salt();

        @Override
        @Invoker("frequency")
        float gv2$frequency();

        @Override
        @Invoker("frequencyReductionMethod")
        net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.FrequencyReductionMethod gv2$frequencyReductionMethod();
    }

    @Mixin(AbstractSpreadingStructurePlacement.class)
    public static abstract class StructureFrequency {
        @Shadow protected abstract boolean isPlacementChunk(ChunkGeneratorStructureState state, int x, int z);

        @Inject(method = "isStructureChunk", at = @At("HEAD"), cancellable = true)
        private void gv2$scaleFrequency(ChunkGeneratorStructureState state, int x, int z,
                                        CallbackInfoReturnable<Boolean> cir) {
            var placement = (AbstractSpreadingStructurePlacement) (Object) this;
            if (!isPlacementChunk(state, x, z)
                    || !WorldDecayStructures.passesScaledFrequency(placement, state, x, z)) {
                cir.setReturnValue(false);
                return;
            }
            cir.setReturnValue(placement.applyInteractionsWithOtherStructures(state, x, z));
        }
    }

    @Mixin(RandomSpreadStructurePlacement.class)
    public static abstract class RandomSpreadFrequency {
        @Shadow @Final private int spacing;
        @Shadow @Final private int separation;
        @Shadow @Final private net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType spreadType;

        @Inject(method = "isPlacementChunk", at = @At("HEAD"), cancellable = true)
        private void gv2$extraPlacements(
                ChunkGeneratorStructureState state,
                int x,
                int z,
                CallbackInfoReturnable<Boolean> cir) {
            if (WorldDecayStructures.isAdditionalRandomSpreadChunk(
                    (RandomSpreadStructurePlacement) (Object) this, state,
                    spacing, separation, spreadType, x, z)) cir.setReturnValue(true);
        }
    }
}
