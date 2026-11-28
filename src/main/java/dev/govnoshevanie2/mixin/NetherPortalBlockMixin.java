package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.NetherPortalLinks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.PortalForcer;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.sugar.Local;

import java.util.Optional;

/** Reuses the last successful player route while leaving vanilla to build the actual transition. */
@Mixin(targets = "net.minecraft.world.level.block.NetherPortalBlock")
abstract class NetherPortalBlockMixin {
    @WrapOperation(method = "getExitPortal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/portal/PortalForcer;findClosestPortalPosition(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/level/border/WorldBorder;)Ljava/util/Optional;"))
    private Optional<BlockPos> gv2$findLinkedReturn(PortalForcer forcer, BlockPos destinationSearch,
            boolean isNether, WorldBorder border, Operation<Optional<BlockPos>> original,
            @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) ServerLevel destinationLevel,
            @Local(argsOnly = true, ordinal = 0) BlockPos sourcePortal) {
        Optional<BlockPos> linked = NetherPortalLinks.findReturn(entity, sourcePortal, destinationLevel, border);
        return linked.isPresent() ? linked : original.call(forcer, destinationSearch, isNether, border);
    }

    @WrapOperation(method = "getExitPortal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/NetherPortalBlock;getDimensionTransitionFromExit(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/BlockUtil$FoundRectangle;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/portal/TeleportTransition$PostTeleportTransition;)Lnet/minecraft/world/level/portal/TeleportTransition;"))
    private TeleportTransition gv2$rememberSuccessfulRoute(Entity entity, BlockPos sourcePortal,
            BlockUtil.FoundRectangle destinationRectangle, ServerLevel destinationLevel,
            TeleportTransition.PostTeleportTransition postTeleport, Operation<TeleportTransition> original) {
        TeleportTransition transition = original.call(entity, sourcePortal, destinationRectangle,
                destinationLevel, postTeleport);
        if (!(entity instanceof ServerPlayer)) return transition;

        NetherPortalLinks.Endpoint source = NetherPortalLinks.sourceEndpoint(entity, sourcePortal);
        NetherPortalLinks.Endpoint destination = NetherPortalLinks.endpoint(destinationLevel, destinationRectangle);
        if (source == null || destination == null) return transition;

        TeleportTransition.PostTeleportTransition remember = transition.postTeleportTransition().then(
                arrived -> NetherPortalLinks.remember(arrived, source, destination));
        return new TeleportTransition(transition.newLevel(), transition.position(), transition.deltaMovement(),
                transition.yRot(), transition.xRot(), transition.missingRespawnBlock(), transition.asPassenger(),
                transition.relatives(), remember);
    }
}
