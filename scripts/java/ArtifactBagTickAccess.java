package dev.govnoshevanie2.fixture;

import dev.govnoshevanie2.ArtifactBags;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ArtifactBags.class)
public interface ArtifactBagTickAccess {
    @Invoker("tick") static void tick(MinecraftServer server){throw new AssertionError("mixin not applied");}
}
