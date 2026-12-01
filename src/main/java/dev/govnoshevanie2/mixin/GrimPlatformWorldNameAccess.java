package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Type-exact bridge to Grim's PlatformWorld.getName() dimension key. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.platform.api.world.PlatformWorld", remap = false)
public interface GrimPlatformWorldNameAccess {
    @Invoker(value = "getName", remap = false)
    String govnoshevanie2$worldName();
}
