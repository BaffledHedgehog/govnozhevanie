package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Bounded real-client scene for Resonator near-range visibility. */
public final class ResonatorRangeFixture implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
    private ServerPlayer player;
    private boolean prepared, started;
    private int ticks;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (++ticks > 1200) throw new AssertionError("Resonator range fixture timed out");
                if (player == null || player.isRemoved()) {
                    player = server.getPlayerList().getPlayerByName("GV2BloomCheck");
                    if (player == null) return;
                }
                Files.createDirectories(work);
                if (!prepared) prepare();
                Path request = work.resolve("resonator-range-request.txt");
                if (!started && Files.exists(request) && Files.readString(request).trim().equals("start")) startPulse();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> restore());
    }

    private void prepare() throws Exception {
        prepared = true;
        Files.deleteIfExists(work.resolve("resonator-range-request.txt"));
        Files.deleteIfExists(work.resolve("resonator-range-active.txt"));
        Files.deleteIfExists(work.resolve("resonator-range-scene-ready.txt"));
        Files.deleteIfExists(work.resolve("resonator-range-client-result.json"));
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.getInventory().clearContent();
        player.inventoryMenu.broadcastFullState();
        player.teleportTo(player.level(), 0.5, 200, 8.5, Set.of(), 0, 0, false);

        // A dark rear plane keeps the six samples legible in framebuffer captures.
        for (int x = -10; x <= 10; x++) for (int y = 197; y <= 206; y++)
            place(new BlockPos(x, y, 42), Blocks.DEEPSLATE.defaultBlockState());

        // Distances are measured along +Z from the fixed camera. Mild X offsets
        // keep all samples in the base cone and separate their silhouettes.
        int[] distances = {3, 6, 10, 14, 20, 30};
        int[] xs = {-1, 1, -2, 3, 4, 5};
        var copper=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("copper_block"));
        var metals = new net.minecraft.world.level.block.Block[]{
                copper, Blocks.GOLD_BLOCK, Blocks.IRON_BLOCK,
                copper, Blocks.GOLD_BLOCK, Blocks.IRON_BLOCK
        };
        for (int i = 0; i < distances.length; i++)
            place(new BlockPos(xs[i], 201, 8 + distances[i]), metals[i].defaultBlockState());

        // The far positive-X samples sit behind this short stone screen;
        // nearer samples remain exposed as controls.
        for (int x = 1; x <= 4; x++) for (int y = 199; y <= 203; y++)
            place(new BlockPos(x, y, 20), Blocks.STONE.defaultBlockState());

        Files.writeString(work.resolve("resonator-range-scene-ready.txt"), "ready");
    }

    private void startPulse() {
        started = true;
        var stack = Content.RESONATOR.getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        Resonance.use(player, InteractionHand.MAIN_HAND);
        try {
            Files.writeString(work.resolve("resonator-range-active.txt"), "active");
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private void place(BlockPos pos, BlockState state) {
        original.putIfAbsent(pos.immutable(), player.level().getBlockState(pos));
        player.level().setBlock(pos, state, 3);
    }

    private void restore() {
        if (player == null || player.level() == null) return;
        for (var entry : original.entrySet()) player.level().setBlock(entry.getKey(), entry.getValue(), 3);
        original.clear();
    }
}
