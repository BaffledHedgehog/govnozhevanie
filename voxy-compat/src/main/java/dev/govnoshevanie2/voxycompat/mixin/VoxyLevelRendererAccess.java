package dev.govnoshevanie2.voxycompat.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Voxy's own LevelRenderer mixin supplies these methods when its exact dependency is present. */
@Pseudo
@Mixin(value = LevelRenderer.class, remap = false, priority = 900)
public interface VoxyLevelRendererAccess {
    @Invoker(value = "voxy$shutdownRenderer", remap = false)
    void govnoshevanie2$shutdownRenderer();

    @Invoker(value = "voxy$createRenderer", remap = false)
    void govnoshevanie2$createRenderer();
}
