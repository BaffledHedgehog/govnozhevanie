package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusGrimConversionRegistry;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.RegistryAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

/** Scopes native registry IDs to Grim's own ItemStack conversion call. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.platform.fabric.mc261.Fabric261ConversionUtil", remap = false)
abstract class NexusGrimFabricItemConversionMixin {
    @ModifyExpressionValue(
            method = "fromFabricItemStack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;registryAccess()Lnet/minecraft/core/RegistryAccess$Frozen;"))
    private RegistryAccess.Frozen nexus$useSameRegistrySnapshot(RegistryAccess.Frozen original) {
        RegistryAccess.Frozen snapshot = NexusGrimConversionRegistry.current();
        return snapshot == null ? original : snapshot;
    }

    @WrapMethod(method = "fromFabricItemStack")
    private ItemStack nexus$withNativeRegistries(Object stack, Operation<ItemStack> original) {
        PacketContext context = PacketContext.get();
        MinecraftServer server = context == null ? null : context.get(PacketContext.SERVER_INSTANCE);
        if (server == null) return original.call(stack);
        // Grim's converter encodes through FABRIC_SERVER.registryAccess(). Sample that same
        // server registry at the conversion boundary instead of trusting an older context copy.
        RegistryAccess.Frozen access = server.registryAccess();
        return NexusGrimConversionRegistry.with(access, () -> original.call(stack));
    }
}
