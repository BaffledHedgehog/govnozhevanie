package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.BoatItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps near-surface underwater boat-item hits from creating a hull far below the waterline. */
@Mixin(BoatItem.class)
abstract class BoatPlacementSurfaceMixin {
    private static final int MAX_WATER_BLOCKS = 3;

    @ModifyExpressionValue(method = "getBoat", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/HitResult;getLocation()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 govnoshevanie2$raiseUnderwaterPlacementToNearbySurface(Vec3 hit,
            @Local(argsOnly = true) Level level) {
        if (!(level instanceof ServerLevel serverLevel)) return hit;

        BlockPos pos = BlockPos.containing(hit);
        if (!serverLevel.hasChunkAt(pos)) return hit;

        double surfaceY = hit.y;
        BlockPos.MutableBlockPos cursor = pos.mutable();
        for (int depth = 0; depth < MAX_WATER_BLOCKS; depth++) {
            if (!serverLevel.hasChunkAt(cursor)) return hit;
            FluidState fluid = serverLevel.getFluidState(cursor);
            if (!fluid.is(FluidTags.WATER)
                    || !serverLevel.getBlockState(cursor).getCollisionShape(serverLevel, cursor).isEmpty()) {
                return hit;
            }

            surfaceY = cursor.getY() + fluid.getHeight(serverLevel, cursor);
            if (hit.y >= surfaceY - 1.0E-4) return hit;

            cursor.move(Direction.UP);
            if (!serverLevel.hasChunkAt(cursor)) return hit;
            FluidState above = serverLevel.getFluidState(cursor);
            if (!above.is(FluidTags.WATER)) {
                return new Vec3(hit.x, surfaceY, hit.z);
            }
        }
        return hit;
    }
}
