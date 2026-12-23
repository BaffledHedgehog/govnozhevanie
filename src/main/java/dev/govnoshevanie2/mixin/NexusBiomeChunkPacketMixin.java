package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusBiomePacketPalette;
import dev.govnoshevanie2.NexusBiomeWireSource;
import net.minecraft.core.RegistryAccess;
import org.spongepowered.asm.mixin.Unique;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientboundLevelChunkPacketData.class)
public abstract class NexusBiomeChunkPacketMixin implements NexusBiomeWireSource {
    @Unique private RegistryAccess nexus$wireRegistries;
    @Unique private int nexus$wireSections;
    @Override public RegistryAccess nexus$sourceRegistries() { return nexus$wireRegistries; }
    @Override public int nexus$sectionCount() { return nexus$wireSections; }
    @ModifyReturnValue(method="lambda$static$2",at=@At("RETURN"))
    private static byte[] nexus$recipientBiomes(byte[] bytes, ClientboundLevelChunkPacketData data) {
        return dev.govnoshevanie2.NexusRegistryPackets.forEncoding(bytes, (NexusBiomeWireSource) data, true);
    }
    @Inject(method = "<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V", at = @At("HEAD"))
    private static void nexus$prepareBiomePalettes(LevelChunk chunk, CallbackInfo ci) {
        NexusBiomePacketPalette.push(chunk);
    }

    @Redirect(method = "calculateChunkSize",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;getSections()[Lnet/minecraft/world/level/chunk/LevelChunkSection;"))
    private static LevelChunkSection[] nexus$packetSectionsForSize(LevelChunk chunk) {
        return NexusBiomePacketPalette.packetSections(chunk);
    }

    @Redirect(method = "extractChunkData",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;getSections()[Lnet/minecraft/world/level/chunk/LevelChunkSection;"))
    private static LevelChunkSection[] nexus$packetSectionsForWrite(LevelChunk chunk) {
        return NexusBiomePacketPalette.packetSections(chunk);
    }

    @Redirect(method = "<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundLevelChunkPacketData;extractChunkData(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/world/level/chunk/LevelChunk;)V"))
    private void nexus$writeBiomePalettes(FriendlyByteBuf buffer, LevelChunk chunk) {
        nexus$wireRegistries = chunk.getLevel().registryAccess();
        nexus$wireSections = chunk.getSectionsCount();
        try {
            ClientboundLevelChunkPacketData.extractChunkData(buffer, chunk);
        } finally {
            NexusBiomePacketPalette.pop(chunk);
        }
    }
}
