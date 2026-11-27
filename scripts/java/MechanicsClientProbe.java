package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Isolated real-client check for stack components, map pixels, and simultaneous native cracks. */
public final class MechanicsClientProbe implements ClientModInitializer {
    private static final int MAX_TICKS = 1200;
    private static final long[] EXPECTED_BLOCKS = new long[8];
    private static final Map<Long, Integer> LAST_STAGE = new HashMap<>();
    private static final Map<Long, Integer> ADVANCED_BLOCKS = new HashMap<>();
    private static final Map<Integer, Long> ACTIVE_BREAKERS = new HashMap<>();
    private static final Set<Long> CLEARED_BLOCKS = new HashSet<>();
    private static final Set<Long> RESTARTED_BLOCKS = new HashSet<>();
    private static int ticks, stageAdvances;

    static {
        int i = 0;
        for (int x = -600; x <= -597; x++) for (int z = 484; z <= 485; z++)
            EXPECTED_BLOCKS[i++] = new BlockPos(x, 314, z).asLong();
    }

    private int phase, phaseTicks;
    private boolean inventoryCapturePending, inventoryCaptured, mapCapturePending, mapCaptured;
    private boolean crackCapturePending, crackCaptured, stopped, mapUseRequested, midCrackCaptured;
    private boolean stacksPassed, mapPassed, cracksPassed;
    private String stackJson = "{}", mapJson = "{}", crackJson = "{}";
    private int mapWaitTicks;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[mechanics-client-probe] registered; waiting for GV2RenderTest fixture");
    }

    /** Called by the packet mixin before vanilla stores its per-breaker progress state. */
    public static synchronized void recordCrack(ClientboundBlockDestructionPacket packet) {
        long pos = packet.getPos().asLong();
        if (!expected(pos) || packet.getId() >= 0) return;
        int progress = packet.getProgress();
        if (progress < 0 || progress > 9) {
            if (LAST_STAGE.containsKey(pos)) CLEARED_BLOCKS.add(pos);
            LAST_STAGE.remove(pos);
            ACTIVE_BREAKERS.remove(packet.getId());
            return;
        }
        ACTIVE_BREAKERS.put(packet.getId(), pos);
        if (CLEARED_BLOCKS.contains(pos) && progress <= 2) RESTARTED_BLOCKS.add(pos);
        Integer old = LAST_STAGE.put(pos, progress);
        if (old != null && progress > old) {
            stageAdvances++;
            ADVANCED_BLOCKS.put(pos, Math.max(ADVANCED_BLOCKS.getOrDefault(pos, 0), progress));
        }
    }

    private static boolean expected(long pos) {
        for (long expected : EXPECTED_BLOCKS) if (expected == pos) return true;
        return false;
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        if (++ticks > MAX_TICKS) { finish(minecraft, "TIMEOUT"); return; }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            System.out.println("[mechanics-client-probe] enabled required server resource pack");
        }
        if (minecraft.player == null || minecraft.level == null) return;
        if (minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) minecraft.gui.setScreen(null);
        if (minecraft.gui.screen() != null && phase != 1) return;
        phaseTicks++;

        if (phase == 0) {
            ItemStack[] actual = new ItemStack[7];
            ItemStack[] expected = {
                    Items.ENDER_PEARL.getDefaultInstance(), Items.SNOWBALL.getDefaultInstance(),
                    Items.BAMBOO_RAFT.getDefaultInstance(), Items.POTION.getDefaultInstance(),
                    Items.WRITABLE_BOOK.getDefaultInstance(), Items.MUSIC_DISC_13.getDefaultInstance(),
                    Items.DIAMOND_HORSE_ARMOR.getDefaultInstance()
            };
            boolean ready = true;
            for (int slot = 0; slot < actual.length; slot++) {
                actual[slot] = minecraft.player.getInventory().getItem(slot);
                ready &= actual[slot].is(expected[slot].getItem()) && actual[slot].getCount() == 64
                        && actual[slot].getMaxStackSize() == 64;
            }
            ItemStack wolf = minecraft.player.getInventory().getItem(8);
            ready &= wolf.is(Items.WOLF_ARMOR) && wolf.getCount() == 1 && wolf.getMaxStackSize() == 1
                    && wolf.getMaxDamage() > 0;
            if (!ready) {
                if (phaseTicks % 100 == 0) System.out.println("[mechanics-client-probe] waiting for exact server stacks");
                if (phaseTicks > 300) {
                    stacksPassed = false;
                    stackJson = stackReport(minecraft, expected);
                    openInventory(minecraft);
                }
                return;
            }
            stacksPassed = true;
            stackJson = stackReport(minecraft, expected);
            openInventory(minecraft);
            return;
        }

        if (phase == 1) {
            if (inventoryCapturePending && !inventoryCaptured) return;
            minecraft.gui.setScreen(null);
            ItemStack map = minecraft.player.getInventory().getItem(7);
            var mapId = map.get(DataComponents.MAP_ID);
            MapItemSavedData data = mapId == null ? null : minecraft.level.getMapData(mapId);
            mapWaitTicks++;
            selectSlot(minecraft, 7);
            if (!mapUseRequested) {
                minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
                mapUseRequested = true;
            }
            int visiblePixels = data == null ? 0 : countVisible(data.colors);
            int colors = data == null ? 0 : countDistinctVisible(data.colors);
            if (mapWaitTicks < 30 || data == null || visiblePixels < 16 || colors < 2) {
                if (mapWaitTicks > 400) {
                    mapPassed = false;
                    mapJson = mapReport(map, data, visiblePixels, colors);
                    phase = 2; phaseTicks = 0;
                }
                return;
            }
            mapPassed = colors >= 2;
            mapJson = mapReport(map, data, visiblePixels, colors);
            mapCapturePending = true;
            capture(minecraft, "mechanics-storm-map.png", () -> {
                mapCaptured = true;
                mapCapturePending = false;
                phase = 2;
                phaseTicks = 0;
                selectSlot(minecraft, 0);
            });
            return;
        }

        if (phase == 2) {
            if (mapCapturePending && !mapCaptured) return;
            if (crackCapturePending) return;
            minecraft.gui.setScreen(null);
            selectSlot(minecraft, 0);
            var snapshot = crackSnapshot();
            if (!snapshot.ready) {
                if (phaseTicks % 80 == 0) System.out.println("[mechanics-client-probe] waiting for 8 active native cracks; " + snapshot.json);
                if (phaseTicks > 600) {
                    cracksPassed = false;
                    crackJson = snapshot.json;
                    finish(minecraft, "FAIL");
                }
                return;
            }
            cracksPassed = true;
            crackJson = snapshot.json;
            crackCapturePending = true;
            capture(minecraft, "mechanics-ore-cracks.png", () -> {
                crackCaptured = true;
                crackCapturePending = false;
                midCrackCaptured = true;
                phase = 3;
                phaseTicks = 0;
            });
            return;
        }

        if (phase == 3) {
            var snapshot = cycleSnapshot();
            if (snapshot.ready) {
                cracksPassed = true;
                crackJson = snapshot.json;
                finish(minecraft, stacksPassed && mapPassed && cracksPassed && midCrackCaptured ? "PASS" : "FAIL");
            } else if (phaseTicks % 100 == 0) {
                System.out.println("[mechanics-client-probe] waiting for all native cracks to clear and restart; " + snapshot.json);
            }
            if (phaseTicks > 500 && !stopped) {
                cracksPassed = false;
                crackJson = snapshot.json;
                finish(minecraft, "FAIL");
            }
        }
    }

    private void openInventory(Minecraft minecraft) {
        phase = 1;
        phaseTicks = 0;
        inventoryCapturePending = true;
        minecraft.gui.setScreen(new InventoryScreen(minecraft.player));
        capture(minecraft, "mechanics-inventory.png", () -> {
            inventoryCaptured = true;
            inventoryCapturePending = false;
        });
    }

    private static String stackReport(Minecraft minecraft, ItemStack[] expected) {
        boolean passed = true;
        StringBuilder result = new StringBuilder("{\"slots\":[");
        for (int slot = 0; slot < expected.length; slot++) {
            if (slot != 0) result.append(',');
            ItemStack actual = minecraft.player.getInventory().getItem(slot);
            passed &= actual.is(expected[slot].getItem()) && actual.getCount() == 64 && actual.getMaxStackSize() == 64;
            result.append("{\"slot\":").append(slot).append(",\"id\":\"")
                    .append(BuiltInRegistries.ITEM.getKey(actual.getItem())).append("\",\"count\":")
                    .append(actual.getCount()).append(",\"max\":").append(actual.getMaxStackSize()).append('}');
        }
        ItemStack actualWolf = minecraft.player.getInventory().getItem(8);
        boolean wolfPassed = actualWolf.is(Items.WOLF_ARMOR) && actualWolf.getCount() == 1
                && actualWolf.getMaxStackSize() == 1 && actualWolf.getMaxDamage() > 0;
        passed &= wolfPassed;
        return result.append("],\"wolf_armor\":{\"id\":\"")
                .append(BuiltInRegistries.ITEM.getKey(actualWolf.getItem())).append("\",\"count\":")
                .append(actualWolf.getCount()).append(",\"max\":").append(actualWolf.getMaxStackSize())
                .append(",\"max_damage\":").append(actualWolf.getMaxDamage()).append("},\"wolf_preserved\":")
                .append(wolfPassed).append(",\"inventory_size\":").append(minecraft.player.getInventory().getContainerSize())
                .append("},\"passed\":").append(passed).append('}')
                .toString();
    }

    private static String mapReport(ItemStack stack, MapItemSavedData data, int visible, int colors) {
        var mapId = stack.get(DataComponents.MAP_ID);
        return "{\"id\":\"" + BuiltInRegistries.ITEM.getKey(stack.getItem()) + "\",\"map_id\":"
                + (mapId == null ? -1 : mapId.id()) + ",\"pixels\":" + visible + ",\"visible_colors\":" + colors
                + ",\"has_map_data\":" + (data != null) + ",\"passed\":" + (data != null && visible >= 16 && colors >= 2) + "}";
    }

    private static int countVisible(byte[] pixels) {
        int count = 0;
        for (byte color : pixels) if (color != 0) count++;
        return count;
    }

    private static int countDistinctVisible(byte[] pixels) {
        Set<Integer> colors = new HashSet<>();
        for (byte color : pixels) if (color != 0) colors.add(color & 0xff);
        return colors.size();
    }

    private static CrackSnapshot crackSnapshot() {
        synchronized (MechanicsClientProbe.class) {
            Set<Long> activePositions = new HashSet<>(ACTIVE_BREAKERS.values());
            Set<Integer> ids = new HashSet<>(ACTIVE_BREAKERS.keySet());
            int minStage = 10, maxStage = -1;
            for (long pos : activePositions) {
                int stage = LAST_STAGE.getOrDefault(pos, -1);
                minStage = Math.min(minStage, stage);
                maxStage = Math.max(maxStage, stage);
            }
            boolean allExpected = activePositions.size() == 8 && ids.size() == 8;
            for (long pos : EXPECTED_BLOCKS) allExpected &= activePositions.contains(pos);
            boolean advanced = stageAdvances >= 8 && ADVANCED_BLOCKS.size() == 8;
            String json = "{\"active_positions\":" + activePositions.size() + ",\"unique_negative_ids\":"
                    + ids.size() + ",\"min_stage\":" + minStage + ",\"max_stage\":" + maxStage
                    + ",\"stage_advances\":" + stageAdvances + ",\"advanced_positions\":" + ADVANCED_BLOCKS.size()
                    + ",\"all_expected_positions\":" + allExpected + ",\"passed\":"
                    + (allExpected && advanced && minStage >= 0) + "}";
            return new CrackSnapshot(allExpected && advanced && minStage >= 0, json);
        }
    }

    private static CrackSnapshot cycleSnapshot() {
        synchronized (MechanicsClientProbe.class) {
            Set<Long> activePositions = new HashSet<>(ACTIVE_BREAKERS.values());
            Set<Integer> ids = new HashSet<>(ACTIVE_BREAKERS.keySet());
            boolean allCleared = CLEARED_BLOCKS.size() == 8;
            boolean allRestarted = RESTARTED_BLOCKS.size() == 8;
            boolean lowStages = true;
            for (long pos : EXPECTED_BLOCKS) {
                allCleared &= CLEARED_BLOCKS.contains(pos);
                allRestarted &= RESTARTED_BLOCKS.contains(pos);
                lowStages &= LAST_STAGE.getOrDefault(pos, 10) <= 2 && LAST_STAGE.containsKey(pos);
            }
            String json = "{\"mid_cycle\":" + crackSnapshot().json + ",\"cleared_positions\":"
                    + CLEARED_BLOCKS.size() + ",\"restarted_positions\":" + RESTARTED_BLOCKS.size()
                    + ",\"post_cycle_active_positions\":" + activePositions.size()
                    + ",\"post_cycle_unique_negative_ids\":" + ids.size() + ",\"post_cycle_stages_0_to_2\":"
                    + lowStages + ",\"passed\":" + (allCleared && allRestarted && lowStages
                        && activePositions.size() == 8 && ids.size() == 8) + "}";
            return new CrackSnapshot(allCleared && allRestarted && lowStages
                    && activePositions.size() == 8 && ids.size() == 8, json);
        }
    }

    private static void capture(Minecraft minecraft, String filename, Runnable complete) {
        Screenshot.grab(minecraft.gameDirectory, filename, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> {
                    System.out.println("[mechanics-client-probe] screenshot " + filename + ": " + result.getString());
                    minecraft.execute(complete);
                });
    }

    private static void selectSlot(Minecraft minecraft, int slot) {
        minecraft.player.getInventory().setSelectedSlot(slot);
        minecraft.player.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    private void finish(Minecraft minecraft, String status) {
        if (stopped) return;
        stopped = true;
        CrackSnapshot finalCracks = crackSnapshot();
        String json = "{\"status\":\"" + status + "\",\"stacks\":" + stackJson + ",\"storm_map\":" + mapJson
                + ",\"cracks\":" + (crackJson.equals("{}") ? finalCracks.json : crackJson)
                + ",\"screenshots\":[\"screenshots/mechanics-inventory.png\","
                + "\"screenshots/mechanics-storm-map.png\",\"screenshots/mechanics-ore-cracks.png\"]}";
        System.out.println("GV2_MECHANICS_CLIENT_PROBE " + json);
        try { Files.writeString(minecraft.gameDirectory.toPath().resolve("mechanics-client-result.json"), json); }
        catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("[mechanics-client-probe] stopping isolated client");
        minecraft.stop();
    }

    private record CrackSnapshot(boolean ready, String json) {}
}
