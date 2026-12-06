package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

public final class WorldDecayJigsawMixin {
    @Mixin(JigsawStructure.class)
    public static abstract class StructureDepth {
        @ModifyConstant(method="lambda$static$0",constant=@Constant(intValue=20))
        private static int gv2$depthCodec(int original){return Integer.MAX_VALUE;}

        @ModifyArg(method="findGenerationPoint",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/structure/pools/JigsawPlacement;addPieces(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;Lnet/minecraft/core/Holder;Ljava/util/Optional;ILnet/minecraft/core/BlockPos;ZLjava/util/Optional;Lnet/minecraft/world/level/levelgen/structure/structures/JigsawStructure$MaxDistance;Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;Lnet/minecraft/world/level/levelgen/structure/pools/DimensionPadding;Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)Ljava/util/Optional;"),index=3)
        private int gv2$depth(int original,@Local(argsOnly=true) Structure.GenerationContext generation){
            if(!(generation.heightAccessor() instanceof LevelAccessor level))return original;
            var context=WorldDecay.context(level);if(!context.enabled())return original;
            double extra=WorldDecayRules.extraJigsawDepth(context.distance(generation.chunkPos().getMiddleBlockX(),generation.chunkPos().getMiddleBlockZ()));
            int whole=(int)extra;
            long hash=WorldDecayRules.mix(generation.seed() ^ generation.chunkPos().pack());
            int fraction=(hash>>>11)*0x1.0p-53<extra-whole?1:0;
            return (int)Math.min(Integer.MAX_VALUE,(long)original+whole+fraction);
        }
        @ModifyArg(method="findGenerationPoint",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/structure/pools/JigsawPlacement;addPieces(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;Lnet/minecraft/core/Holder;Ljava/util/Optional;ILnet/minecraft/core/BlockPos;ZLjava/util/Optional;Lnet/minecraft/world/level/levelgen/structure/structures/JigsawStructure$MaxDistance;Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;Lnet/minecraft/world/level/levelgen/structure/pools/DimensionPadding;Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)Ljava/util/Optional;"),index=7)
        private JigsawStructure.MaxDistance gv2$radius(JigsawStructure.MaxDistance original,@Local(argsOnly=true) Structure.GenerationContext generation){
            if(!(generation.heightAccessor() instanceof LevelAccessor level))return original;
            var context=WorldDecay.context(level);if(!context.enabled())return original;
            double extra=WorldDecayRules.extraJigsawDepth(context.distance(generation.chunkPos().getMiddleBlockX(),generation.chunkPos().getMiddleBlockZ()));
            int horizontal=(int)Math.min(128,original.horizontal()+8*extra);
            int vertical=(int)Math.min(128,original.vertical()+8*extra);
            return new JigsawStructure.MaxDistance(horizontal,vertical);
        }
    }
    @Mixin(targets="net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement$Placer")
    public static abstract class PieceBudget {
        @Shadow @Final private List<?> pieces;
        @Shadow @Final private int maxDepth;
        @Unique private long gv2$voxelWork;
        @Inject(method="tryPlacingChildren",at=@At("HEAD"),cancellable=true)
        private void gv2$bound(CallbackInfo ci){if(pieces.size()>=4096 || maxDepth>20 && gv2$voxelWork>=32_000_000)ci.cancel();}
        @Inject(method="tryPlacingChildren",at=@At(value="INVOKE",target="Ljava/util/List;add(Ljava/lang/Object;)Z"),cancellable=true)
        private void gv2$boundBeforeAdd(CallbackInfo ci){if(pieces.size()>=4096)ci.cancel();}
        @Inject(method="tryPlacingChildren",at={@At(value="INVOKE",target="Lnet/minecraft/world/phys/shapes/Shapes;joinUnoptimized(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/BooleanOp;)Lnet/minecraft/world/phys/shapes/VoxelShape;"),@At(value="INVOKE",target="Lnet/minecraft/world/phys/shapes/Shapes;joinIsNotEmpty(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/BooleanOp;)Z")},cancellable=true)
        private void gv2$voxelBudget(CallbackInfo ci,@Local(argsOnly=true) org.apache.commons.lang3.mutable.MutableObject<net.minecraft.world.phys.shapes.VoxelShape> space){
            if(maxDepth<=20)return;
            var grid=((ShapeGrid)space.getValue()).gv2$grid();
            long cells=Math.max(1,(long)(grid.getXSize()+2)*(grid.getYSize()+2)*(grid.getZSize()+2));
            gv2$voxelWork+=cells;
            if(cells>2_000_000 || gv2$voxelWork>=32_000_000)ci.cancel();
        }
    }
    @Mixin(net.minecraft.world.phys.shapes.VoxelShape.class)
    public interface ShapeGrid {
        @org.spongepowered.asm.mixin.gen.Accessor("shape") net.minecraft.world.phys.shapes.DiscreteVoxelShape gv2$grid();
    }
}
