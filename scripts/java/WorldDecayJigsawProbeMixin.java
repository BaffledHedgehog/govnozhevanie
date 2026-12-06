package dev.govnoshevanie2.probe.mixin;
import dev.govnoshevanie2.WorldDecayProbe;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(JigsawPlacement.class)
abstract class WorldDecayJigsawProbeMixin {
    @Inject(method="addPieces(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;Lnet/minecraft/core/Holder;Ljava/util/Optional;ILnet/minecraft/core/BlockPos;ZLjava/util/Optional;Lnet/minecraft/world/level/levelgen/structure/structures/JigsawStructure$MaxDistance;Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;Lnet/minecraft/world/level/levelgen/structure/pools/DimensionPadding;Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)Ljava/util/Optional;",at=@At("HEAD"))
    private static void gv2$depth(CallbackInfoReturnable<?> ci,@Local(argsOnly=true) int depth,@Local(argsOnly=true) net.minecraft.world.level.levelgen.structure.structures.JigsawStructure.MaxDistance radius){WorldDecayProbe.observedDepth=depth;WorldDecayProbe.observedRadius=radius.horizontal();}
}
