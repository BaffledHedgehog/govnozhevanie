package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.CopperNetworks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WalkNodeEvaluator.class)
abstract class CopperPathCostMixin extends NodeEvaluator {
    @Inject(method = "getNodeAndUpdateCostToMax", at = @At("RETURN"))
    private void gv2$raiseEnergizedCopperCost(int x, int y, int z, PathType type, float malus,
                                               CallbackInfoReturnable<Node> cir) {
        Node node = cir.getReturnValue();
        if (node == null || malus < 0 || CopperNetworks.isShockImmune(mob)
                || !CopperNetworks.dangerousForPathfinding(currentContext.level(), new BlockPos(x, y, z), mob)) return;
        node.costMalus = Math.max(node.costMalus, 16.0F);
    }
}
