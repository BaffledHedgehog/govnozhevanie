package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.core.IdMapper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import me.drex.antixray.common.util.BitStorageReader;
import me.drex.antixray.common.util.BitStorageWriter;
import me.drex.antixray.common.util.Arguments;
import me.drex.antixray.common.util.ChunkPacketInfo;

/** Agent-only native packet fixture for final global-palette state remapping. */
public final class PaletteWireGuardProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                run(server.overworld().getChunk(0, 0));
                System.out.println("GV2_PALETTE_INCIDENT_SERVER_STATE 35726=" + Block.BLOCK_STATE_REGISTRY.byId(35726));
                System.out.println("GV2_PALETTE_WIRE_GUARD_PASS no-context, contextual, vanilla decoder, storage unchanged");
            } catch (Throwable error) {
                System.err.println("GV2_PALETTE_WIRE_GUARD_FAIL " + error);
                error.printStackTrace();
                throw new IllegalStateException("Palette wire guard fixture failed", error);
            }
        });
    }

    private static void run(LevelChunk nativeChunk) {
        var serverStrategy = Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY);
        var source = new PalettedContainer<>(Blocks.AIR.defaultBlockState(), serverStrategy);
        int nextPosition = 0;
        for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size() && nextPosition < 256; id++) {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
            if (state == null || !net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())
                    .getNamespace().equals("minecraft")) continue;
            set(source, nextPosition++, state);
        }
        if (nextPosition < 256) throw new AssertionError("could not seed 256 vanilla palette states");
        BlockState custom = Content.ORE.defaultBlockState();
        set(source, nextPosition++, custom);
        require(source.bitsPerEntry() == 16, "fixture did not reach the 16-bit global palette");

        BlockState[] original = snapshot(source);
        PacketContextProvider provider = (PacketContextProvider) new Connection(PacketFlow.SERVERBOUND);
        BlockState defaultMapping = PolymerBlockUtils.getPolymerBlockState(custom, null);
        decodeAsVanilla(write(source, null, nativeChunk), original, custom, defaultMapping);
        BlockState contextualMapping = PacketContext.supplyWithContext(provider,
                () -> PolymerBlockUtils.getPolymerBlockState(custom, PacketContext.get()));
        decodeAsVanilla(write(source, provider, nativeChunk), original, custom, contextualMapping);
        verifyAntixrayWriter(custom);
        requireSnapshot(source, original);
    }

    private static void verifyAntixrayWriter(BlockState custom) {
        int customId = Block.BLOCK_STATE_REGISTRY.getId(custom);
        int vanillaId = PolymerBlockStateWireMapper.toVanillaId(customId, null,
                PolymerBlockStateWireMapper.Source.ANTIXRAY);
        byte[] encoded = new byte[8];
        BitStorageWriter writer = new BitStorageWriter();
        writer.setBuffer(encoded);
        writer.setBits(16);
        writer.setIndex(0);
        writer.write(vanillaId);
        writer.flush();

        BitStorageReader reader = new BitStorageReader();
        reader.setBuffer(encoded);
        reader.setBits(16);
        reader.setIndex(0);
        int decodedId = reader.read();
        BlockState decoded = Block.BLOCK_STATE_REGISTRY.byId(decodedId);
        BlockState expected = PolymerBlockUtils.getPolymerBlockState(custom, null);
        require(decoded != null && decoded == expected,
                "AntiXray final writer emitted an undecodable or wrong vanilla state ID");
    }

    private static FriendlyByteBuf write(PalettedContainer<BlockState> source, PacketContextProvider provider,
            LevelChunk nativeChunk) {
        FriendlyByteBuf output = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var packetInfo = new ChunkPacketInfo<BlockState>(nativeChunk);
            Runnable nativeWrite = () -> ScopedValue.where(Arguments.PACKET_INFO, packetInfo)
                    .where(Arguments.CHUNK_SECTION_INDEX, 0)
                    .run(() -> source.write(output));
            if (provider == null) PacketContext.runWithoutContext(nativeWrite);
            else PacketContext.runWithContext(provider, nativeWrite);
            output.readerIndex(0);
            return output;
        } catch (RuntimeException | Error error) {
            output.release();
            throw error;
        }
    }

    private static void decodeAsVanilla(FriendlyByteBuf input, BlockState[] original, BlockState custom,
            BlockState expectedCustom) {
        try {
            IdMapper<BlockState> vanillaStates = new IdMapper<>();
            for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size(); id++) {
                BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
                if (state != null && net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())
                        .getNamespace().equals("minecraft")) {
                    vanillaStates.addMapping(state, id);
                }
            }
            var clientStrategy = Strategy.createForBlockStates(vanillaStates);
            var decoded = new PalettedContainer<>(Blocks.AIR.defaultBlockState(), clientStrategy);
            decoded.read(input);

            int mappedCustomCount = 0;
            for (int index = 0; index < original.length; index++) {
                BlockState got = get(decoded, index);
                require(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(got.getBlock())
                        .getNamespace().equals("minecraft"), "vanilla decoder returned a mod block at palette slot " + index);
                if (original[index] == custom) {
                    require(got == expectedCustom, "custom block mapped to wrong vanilla state at slot " + index);
                    mappedCustomCount++;
                } else {
                    require(got == original[index], "vanilla block changed at palette slot " + index);
                }
            }
            require(mappedCustomCount > 0, "custom state was not present in the global palette fixture");
        } finally {
            input.release();
        }
    }

    private static BlockState[] snapshot(PalettedContainer<BlockState> container) {
        BlockState[] states = new BlockState[4096];
        for (int index = 0; index < states.length; index++) states[index] = get(container, index);
        return states;
    }

    private static void requireSnapshot(PalettedContainer<BlockState> container, BlockState[] expected) {
        for (int index = 0; index < expected.length; index++) {
            require(get(container, index) == expected[index], "world palette storage mutated at slot " + index);
        }
    }

    private static void set(PalettedContainer<BlockState> container, int index, BlockState state) {
        container.set(index & 15, index >>> 8, index >>> 4 & 15, state);
    }

    private static BlockState get(PalettedContainer<BlockState> container, int index) {
        return container.get(index & 15, index >>> 8, index >>> 4 & 15);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
