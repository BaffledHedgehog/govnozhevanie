package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/** Maps server block-state IDs to IDs that a vanilla client can decode. */
public final class PolymerBlockStateWireMapper {
    public enum Source { NATIVE_PALETTE, ANTIXRAY }

    private static final Logger LOGGER = Logger.getLogger("Govnoshevanie2");
    private static final AtomicBoolean NATIVE_WARNING_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean ANTIXRAY_WARNING_LOGGED = new AtomicBoolean();
    private static volatile int firstNonVanillaId = -1;

    private PolymerBlockStateWireMapper() {}

    public static int toVanillaId(int serverStateId, PacketContext context, Source source) {
        int vanillaPrefixEnd = firstNonVanillaId();
        if (serverStateId >= 0 && serverStateId < vanillaPrefixEnd) return serverStateId;

        BlockState serverState = Block.BLOCK_STATE_REGISTRY.byId(serverStateId);
        BlockState clientState = serverState;
        if (serverState == null) {
            clientState = Blocks.AIR.defaultBlockState();
        } else {
            clientState = PolymerBlockUtils.getPolymerBlockState(serverState, context);
            if (clientState == null
                    || !BuiltInRegistries.BLOCK.getKey(clientState.getBlock()).getNamespace().equals("minecraft")) {
                clientState = Blocks.AIR.defaultBlockState();
            }
        }

        if (clientState == serverState) return serverStateId;
        warnOnce(source);
        return Block.BLOCK_STATE_REGISTRY.getId(clientState);
    }

    private static int firstNonVanillaId() {
        int cached = firstNonVanillaId;
        if (cached >= 0) return cached;
        synchronized (PolymerBlockStateWireMapper.class) {
            cached = firstNonVanillaId;
            if (cached >= 0) return cached;
            int registrySize = Block.BLOCK_STATE_REGISTRY.size();
            for (int id = 0; id < registrySize; id++) {
                BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
                if (state != null && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft")) {
                    firstNonVanillaId = id;
                    return id;
                }
            }
            firstNonVanillaId = registrySize;
            return registrySize;
        }
    }

    private static void warnOnce(Source source) {
        AtomicBoolean logged = source == Source.ANTIXRAY ? ANTIXRAY_WARNING_LOGGED : NATIVE_WARNING_LOGGED;
        if (logged.compareAndSet(false, true)) {
            String message = source == Source.ANTIXRAY
                    ? "Mapped AntiXray replacement block state to a vanilla client state"
                    : "Repaired non-vanilla block state IDs in final global palette wire data";
            LOGGER.warning(message);
        }
    }
}
