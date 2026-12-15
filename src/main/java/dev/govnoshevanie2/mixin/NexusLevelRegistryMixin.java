package dev.govnoshevanie2.mixin;

import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Player/container saves must resolve generated keys even in levels created before their publication. */
@Mixin(Level.class)
public abstract class NexusLevelRegistryMixin {
    @Inject(method="registryAccess",at=@At("RETURN"),cancellable=true)
    private void nexus$currentRegistries(CallbackInfoReturnable<RegistryAccess> cir){
        if((Object)this instanceof ServerLevel level&&level.getServer()!=null)
            cir.setReturnValue(level.getServer().registryAccess());
    }
}
