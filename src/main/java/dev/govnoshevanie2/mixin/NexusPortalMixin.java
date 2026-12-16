package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public final class NexusPortalMixin {
    @Mixin(EndPortalBlock.class) public static abstract class Forward {
        @Inject(method="entityInside",at=@At("HEAD"),cancellable=true)
        private void nexus$activationOccupant(net.minecraft.world.level.block.state.BlockState state,
                net.minecraft.world.level.Level level,BlockPos pos,Entity entity,
                net.minecraft.world.entity.InsideBlockEffectApplier effects,boolean moving,CallbackInfo ci){
            // Declining the destination is too late: vanilla has already armed
            // its cooldown, which touching the portal continuously refreshes.
            if(level instanceof ServerLevel source&&NexusWorlds.hasRoute(source,pos)
                    &&(NexusWorlds.pendingRoute(source,pos)||NexusPortals.waitingForExit(entity)))ci.cancel();
        }
        @Inject(method="getPortalDestination",at=@At("HEAD"),cancellable=true)
        private void nexus$destination(ServerLevel level,Entity entity,BlockPos pos,CallbackInfoReturnable<TeleportTransition> cir){
            if(NexusWorlds.hasRoute(level,pos))cir.setReturnValue(NexusWorlds.destination(level,entity,pos));
        }
    }
    @Mixin(EndGatewayBlock.class) public static abstract class Return {
        @Inject(method="getPortalDestination",at=@At("HEAD"),cancellable=true)
        private void nexus$return(ServerLevel level,Entity entity,BlockPos pos,CallbackInfoReturnable<TeleportTransition> cir){
            if(NexusProfile.isNexus(level.dimension()))cir.setReturnValue(NexusWorlds.returnToOverworld(level,entity));
        }
    }
}
