package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusWorlds;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Set;

/** Server command completion lists persisted worlds without making them tick. */
@Mixin(CommandSourceStack.class)
abstract class NexusCommandDimensionsMixin {
    @Shadow public abstract MinecraftServer getServer();

    @Inject(method="levels",at=@At("RETURN"),cancellable=true)
    private void nexus$knownDimensions(CallbackInfoReturnable<Set<ResourceKey<Level>>> result) {
        result.setReturnValue(NexusWorlds.dimensionKeys(getServer(),result.getReturnValue()));
    }
}
