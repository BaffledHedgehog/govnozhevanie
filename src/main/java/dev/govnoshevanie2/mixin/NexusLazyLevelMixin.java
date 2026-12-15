package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.NexusWorlds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(MinecraftServer.class)
public abstract class NexusLazyLevelMixin {
    @Inject(method="getLevel",at=@At("RETURN"),cancellable=true)
    private void nexus$restore(ResourceKey<Level> key,CallbackInfoReturnable<ServerLevel> cir){if(cir.getReturnValue()==null)cir.setReturnValue(NexusWorlds.restoreLevel((MinecraftServer)(Object)this,key));}
}
