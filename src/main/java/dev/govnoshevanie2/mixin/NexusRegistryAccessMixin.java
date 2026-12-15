package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
public abstract class NexusRegistryAccessMixin {
    @Inject(method = "reloadableRegistries", at = @At("RETURN"), cancellable = true)
    private void nexus$usePublishedRegistries(CallbackInfoReturnable<ReloadableServerRegistries.Holder> cir) {
        cir.setReturnValue(NexusRegistries.reloadableRegistries(
                (MinecraftServer) (Object) this, cir.getReturnValue()));
    }
}
