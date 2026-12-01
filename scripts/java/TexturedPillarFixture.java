package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Disposable native-client jump/use fixture for textured Polymer block placement. */
public final class TexturedPillarFixture implements ModInitializer {
    private static final String USER = System.getProperty("gv2.pillarUser", "GV2PillarTest");
    private static final BlockPos CENTER = new BlockPos(8, 200, 8);
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> original = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>(240);
    private final List<ChunkPos> forced = new ArrayList<>(1);
    private final long createdAt = System.currentTimeMillis();
    private ServerPlayer player;
    private ServerLevel level;
    private net.minecraft.world.phys.Vec3 returnPos;
    private float returnYaw, returnPitch;
    private GameType returnMode;
    private int age;
    private boolean done, started;
    private boolean vanillaDispenserPlaced, customDispenserPlaced;
    private int vanillaDispenserStack = -1, customDispenserStack = -1;
    private boolean dispenserCasesRun;

    @Override public void onInitialize() {
        if (System.getProperty("gv2.pillarWork") == null) return;
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (player != null && !done) finish("STOPPED");
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals(USER)) return;
            if (player != null && !done) finish("REPLACED");
            player = handler.player;
            level = server.overworld();
            setup();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player) server.execute(() -> finish("DISCONNECTED"));
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        System.out.println("[textured-pillar-fixture] waiting for " + USER);
    }

    private void setup() {
        done = false; started = false; age = 0; rows.clear(); original.clear(); forced.clear();
        dispenserCasesRun = false; vanillaDispenserPlaced = false; customDispenserPlaced = false;
        vanillaDispenserStack = -1; customDispenserStack = -1;
        returnPos = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
        returnMode = player.gameMode.getGameModeForPlayer();
        player.closeContainer(); player.getInventory().clearContent();
        ChunkPos chunk = new ChunkPos(CENTER.getX() >> 4, CENTER.getZ() >> 4);
        if (!level.getForceLoadedChunks().contains(chunk.pack())) {
            level.setChunkForced(chunk.x(), chunk.z(), true); forced.add(chunk);
        }
        // Recover only this fixture's former overflow column from the interrupted run.
        if (Boolean.getBoolean("gv2.pillarCleanupOverflow")) {
            for (int y = CENTER.getY() + 13; y <= CENTER.getY() + 64; y++) {
                BlockPos pos = new BlockPos(CENTER.getX(), y, CENTER.getZ());
                if (level.getBlockState(pos).is(Content.MINER_CORE)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        for (int x = CENTER.getX() - 1; x <= CENTER.getX() + 1; x++)
            for (int z = CENTER.getZ() - 1; z <= CENTER.getZ() + 1; z++) {
                BlockPos pos = new BlockPos(x, CENTER.getY(), z);
                original.put(pos, level.getBlockState(pos));
                level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
            }
        for (int y = CENTER.getY() + 1; y <= CENTER.getY() + 64; y++) {
            BlockPos pos = new BlockPos(CENTER.getX(), y, CENTER.getZ());
            original.put(pos, level.getBlockState(pos));
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().setItem(0, new ItemStack(Content.MINER_CORE_ITEM, 64));
        player.getInventory().setSelectedSlot(0);
        player.teleportTo(level, CENTER.getX() + .5, CENTER.getY() + 1, CENTER.getZ() + .5, Set.of(), 0, 88, false);
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.inventoryMenu.broadcastFullState();
        rows.add("tick,x,y,z,on_ground,selected_slot,selected_count,placed_blocks,feet_block");
        System.out.println("[textured-pillar-fixture] prepared at " + CENTER);
    }

    private void runDispenserCase(BlockPos pos, net.minecraft.world.item.Item item,
                                  net.minecraft.world.level.block.Block expected, boolean custom) {
        var state = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST);
        original.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        original.putIfAbsent(pos.east().immutable(), level.getBlockState(pos.east()));
        level.setBlock(pos, state, 3);
        level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof DispenserBlockEntity dispenser))
            throw new IllegalStateException("Dispenser block entity missing at " + pos);
        dispenser.setItem(0, new ItemStack(item));
        var source = new BlockSource(level, pos, state, dispenser);
        new DefaultDispenseItemBehavior().dispense(source, dispenser.getItem(0));
        boolean placed = level.getBlockState(pos.east()).is(expected);
        if (custom) {
            customDispenserPlaced = placed;
            customDispenserStack = dispenser.getItem(0).getCount();
        } else {
            vanillaDispenserPlaced = placed;
            vanillaDispenserStack = dispenser.getItem(0).getCount();
        }
        System.out.println("[textured-pillar-fixture] dispenser custom=" + custom + " placed=" + placed
                + " remaining=" + (custom ? customDispenserStack : vanillaDispenserStack));
    }

    private void tick() {
        if (done || player == null) return;
        if (!started) {
            try {
                Path ready = Path.of(System.getProperty("gv2.pillarWork", "."))
                        .resolve("textured-pillar-client-ready");
                if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < createdAt) return;
            } catch (Exception error) { throw new RuntimeException(error); }
            started = true;
            System.out.println("[textured-pillar-fixture] client ready; beginning placement capture");
        }
        age++;
        if (!dispenserCasesRun && age >= 20) {
            dispenserCasesRun = true;
            runDispenserCase(new BlockPos(13, CENTER.getY(), CENTER.getZ()), net.minecraft.world.item.Items.STONE,
                    Blocks.STONE, false);
            runDispenserCase(new BlockPos(17, CENTER.getY(), CENTER.getZ()), Content.MINER_CORE_ITEM,
                    Content.MINER_CORE, true);
        }
        int placed = 0;
        for (int y = CENTER.getY() + 1; y <= CENTER.getY() + 64; y++)
            if (!level.getBlockState(new BlockPos(CENTER.getX(), y, CENTER.getZ())).isAir()) placed++;
        var feet = BlockPos.containing(player.getX(), player.getY() - .01, player.getZ());
        rows.add(age + "," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.onGround() + "," + player.getInventory().getSelectedSlot() + ","
                + player.getInventory().getSelectedItem().getCount() + "," + placed + ","
                + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(feet).getBlock()));
        if (age >= 280) finish("CAPTURED");
    }

    private void finish(String status) {
        if (done) return;
        done = true;
        int placed = 0;
        for (int y = CENTER.getY() + 1; y <= CENTER.getY() + 64; y++)
            if (!level.getBlockState(new BlockPos(CENTER.getX(), y, CENTER.getZ())).isAir()) placed++;
        for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (player != null && player.connection != null) {
            player.getInventory().clearContent();
            if (returnPos != null) player.teleportTo(level, returnPos.x, returnPos.y, returnPos.z, Set.of(), returnYaw, returnPitch, false);
            player.setGameMode(returnMode);
        }
        for (ChunkPos chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
        rows.add(0, "status=" + status + ",pillar_placed_blocks=" + placed
                + ",vanilla_dispenser_placed=" + vanillaDispenserPlaced
                + ",vanilla_dispenser_remaining=" + vanillaDispenserStack
                + ",custom_dispenser_placed=" + customDispenserPlaced
                + ",custom_dispenser_remaining=" + customDispenserStack);
        try { Files.write(Path.of("textured-pillar-server.csv"), rows); }
        catch (Exception error) { error.printStackTrace(); }
        System.out.println("GV2_TEXTURED_PILLAR_SERVER " + status + " age=" + age + " pillarPlaced=" + placed
                + " vanillaDispenser=" + vanillaDispenserPlaced + "/" + vanillaDispenserStack
                + " customDispenser=" + customDispenserPlaced + "/" + customDispenserStack);
    }
}
