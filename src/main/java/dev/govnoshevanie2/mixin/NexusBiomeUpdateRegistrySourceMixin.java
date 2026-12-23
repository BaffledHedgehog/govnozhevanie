package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusBiomePacketPalette;
import dev.govnoshevanie2.NexusBiomeWireSource;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

@Mixin(net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket.ChunkBiomeData.class)
public abstract class NexusBiomeUpdateRegistrySourceMixin implements NexusBiomeWireSource {
    @Unique private RegistryAccess nexus$wireRegistries;
    @Unique private int nexus$wireSections;
    @Override public RegistryAccess nexus$sourceRegistries() { return nexus$wireRegistries; }
    @Override public int nexus$sectionCount() { return nexus$wireSections; }
    @ModifyReturnValue(method="buffer",at=@At("RETURN"))
    private byte[] nexus$recipientBiomes(byte[] bytes) {
        return dev.govnoshevanie2.NexusRegistryPackets.forEncoding(bytes, this, false);
    }
    @Inject(method="<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V", at=@At("HEAD"))
    private static void nexus$source(LevelChunk chunk, CallbackInfo ci) {
        // This record constructor delegates to this(pos, bytes) after calculating its size.
        // HEAD therefore cannot touch this; size preparation itself needs no instance.
        NexusBiomePacketPalette.push(chunk);
    }
    @Redirect(method={"calculateChunkSize","extractChunkData"}, at=@At(value="INVOKE",target="Lnet/minecraft/world/level/chunk/LevelChunk;getSections()[Lnet/minecraft/world/level/chunk/LevelChunkSection;"))
    private static LevelChunkSection[] nexus$sections(LevelChunk chunk) { return NexusBiomePacketPalette.packetSections(chunk); }
    @Redirect(method="<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V", at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/game/ClientboundChunksBiomesPacket$ChunkBiomeData;extractChunkData(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/world/level/chunk/LevelChunk;)V"))
    private void nexus$write(FriendlyByteBuf buffer, LevelChunk chunk) {
        // Native extraction is after the delegating constructor. Publication is server-thread
        // confined; native size calculation/extraction cannot publish another registry batch.
        nexus$wireRegistries = chunk.getLevel().registryAccess();
        nexus$wireSections = chunk.getSectionsCount();
        try { net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket.ChunkBiomeData.extractChunkData(buffer, chunk); }
        finally { NexusBiomePacketPalette.pop(chunk); }
    }
}
