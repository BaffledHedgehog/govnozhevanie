package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Isolated real-client compass interaction fixture; all fixture cells are restored on stop. */
public final class WirelessRedstoneClientFixture implements ModInitializer {
    private static final BlockPos RX = new BlockPos(8, 201, 8), TX = RX.east(2);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerPlayer player;
    private boolean setup, bound, powered, ejected, forced, failed;
    private int age;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (failed) return;
            var level = server.overworld();
            try {
                if (player == null) {
                    player = server.getPlayerList().getPlayerByName("GV2WifiClient");
                    if (player == null) return;
                    ((xyz.nikitacartes.easyauth.interfaces.PlayerAuth) player).easyAuth$setAuthenticated(true);
                    if (!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0, 0))) {
                        level.setChunkForced(0, 0, true); forced = true;
                    }
                    setup = true;
                    for (int x = 7; x <= 12; x++) for (int z = 4; z <= 10; z++) put(level, new BlockPos(x, 200, z), Blocks.STONE.defaultBlockState());
                    put(level, RX, Content.REDSTONE_RECEIVER.defaultBlockState());
                    put(level, TX, Content.REDSTONE_TRANSMITTER.defaultBlockState());
                    put(level, TX.south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                    player.setGameMode(GameType.SURVIVAL);
                    player.getInventory().clearContent();
                    player.getInventory().setItem(0, new ItemStack(Items.COMPASS, 3));
                    player.getInventory().setSelectedSlot(0);
                    player.teleportTo(level, 9.5, 201, 5.5, java.util.Set.of(), 0, 20, false);
                    player.inventoryMenu.broadcastFullState();
                    setup = true;
                }
                int compasses = 0;
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    ItemStack stack = player.getInventory().getItem(i);
                    if (stack.is(Items.COMPASS)) compasses += stack.getCount();
                    bound |= stack.has(DataComponents.LODESTONE_TRACKER);
                }
                int signal = level.getBlockState(RX).getValue(BlockStateProperties.POWER);
                powered |= signal == 15;
                int drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new AABB(7, 200, 7, 13, 204, 11)).stream().filter(e -> e.getItem().is(Items.COMPASS))
                        .mapToInt(e -> e.getItem().getCount()).sum();
                ejected |= powered && signal == 0 && drops == 1 && compasses == 2;
                if (++age > 1600) throw new AssertionError("wireless client fixture timeout");
            } catch (Throwable failure) {
                failed = true; failure.printStackTrace();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            var level = server.overworld();
            boolean pass = !failed && bound && powered && ejected;
            try {
                Path work = Path.of(System.getProperty("gv2.wirelessClientWork"));
                Files.writeString(work.resolve("wireless-client-server.json"), new Gson().toJson(Map.of(
                        "status", pass ? "PASS" : "FAIL", "bound", bound, "powered", powered, "ejected_once", ejected)));
            } catch (Exception failure) { throw new RuntimeException(failure); }
            if (setup) {
                for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
                for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(7, 200, 7, 13, 204, 11))) item.discard();
                player.getInventory().clearContent();
                player.teleportTo(level, .5, 100, .5, java.util.Set.of(), 0, 0, false);
            }
            if (forced) level.setChunkForced(0, 0, false);
        });
    }
    private void put(net.minecraft.server.level.ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) != null) throw new AssertionError("occupied fixture block entity");
        originals.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }
}
