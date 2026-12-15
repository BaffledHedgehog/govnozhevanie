package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Makes PacketEvents rebuild dynamic registries from each client's configuration packets. */
@Pseudo
@Mixin(targets = "com.github.retrooper.packetevents.util.mappings.SynchronizedRegistriesHandler", remap = false)
abstract class NexusPacketEventsRegistryCacheMixin {
    @Shadow @Final @Mutable
    private static boolean FORCE_PER_USER_REGISTRIES;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void nexus$enablePerUserRegistryMappings(CallbackInfo ci) {
        FORCE_PER_USER_REGISTRIES = true;
    }
}
