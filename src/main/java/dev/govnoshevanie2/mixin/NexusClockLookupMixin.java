package dev.govnoshevanie2.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Registry snapshots preserve keys and values, but references have identity equality.
 * Resolve a newer reference against this manager's bounded set of installed clocks. */
@Mixin(ServerClockManager.class)
abstract class NexusClockLookupMixin {
    @Inject(method="getInstance(Lnet/minecraft/core/Holder;)Lnet/minecraft/world/clock/ServerClockManager$ServerClockInstance;",at=@At("HEAD"),cancellable=true)
    private void nexus$clockByKey(Holder<WorldClock> requested,CallbackInfoReturnable<ServerClockManager.ServerClockInstance> cir){
        var access=(NexusClockAccess)this;var clocks=access.nexus$getClocks();
        if(clocks.containsKey(requested))return;
        var key=requested.unwrapKey();
        if(key.isPresent())for(var entry:clocks.entrySet())if(entry.getKey().is(key.get())){cir.setReturnValue(entry.getValue());return;}
        // Native regional difficulty explicitly asks for the Overworld clock even
        // in another dimension. Keep those shared clocks available to generation.
        var server=access.nexus$getServer();
        if(server!=null&&server.clockManager()!=(Object)this)cir.setReturnValue(server.clockManager().getInstance(requested));
    }
}
