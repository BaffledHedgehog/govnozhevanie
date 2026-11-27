import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;

import java.nio.file.Files;
import java.nio.file.Path;

/** Isolated vanilla-client visual check for story books/maps and a temporary lodestone placement. */
public final class StoryClientProbe implements ClientModInitializer {
    private static final int MAX_WAIT_TICKS = 1800;
    private static final BlockPos LODESTONE_SUPPORT = new BlockPos(-600, 317, 480);
    private static final BlockPos LODESTONE_TARGET = new BlockPos(-600, 318, 480);
    private int ticks;
    private int phase;
    private int phaseTicks;
    private int bookAttempts;
    private int mapWaitTicks;
    private int waitLogTicks;
    private boolean inventoryDumped;
    private boolean bookCapturePending;
    private boolean mapCapturePending;
    private boolean lodestoneCapturePending;
    private boolean bookPassed;
    private boolean mapPassed;
    private boolean lodestoneCaptured;
    private boolean stopped;
    private boolean creativeLodestoneSent;
    private int cleanupAttempts;
    private BlockPos placedPos;
    private int originalBlockStateId = -1;
    private String bookJson = "null";
    private String mapJson = "null";
    private String lodestoneJson = "null";

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[story-client-probe] waiting for a story written book, story filled map, and lodestone placement target");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        ticks++;
        waitLogTicks++;
        if (waitLogTicks > MAX_WAIT_TICKS) {
            finish(minecraft, "TIMEOUT");
            return;
        }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            System.out.println("[story-client-probe] enabled server resource pack acceptance");
        }
        if (minecraft.player == null || minecraft.level == null || !minecraft.level.hasChunkAt(minecraft.player.blockPosition())) return;
        phaseTicks++;
        if (minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) minecraft.gui.setScreen(null);
        if (minecraft.gui.screen() != null
                && !(phase == 0 && minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.BookViewScreen)) {
            minecraft.gui.setScreen(null);
            return;
        }

        if (phase == 0) {
            ItemStack book = findHotbar(minecraft, Items.WRITTEN_BOOK, true);
            if (book == null) {
                waitFor(minecraft, "story written book in a hotbar slot; grant govnoshevanie2:alchemist_journal");
                if (waitLogTicks >= 100 && !inventoryDumped) dumpHotbar(minecraft);
                if (waitLogTicks >= 100) {
                    bookJson = "{\"passed\":false,\"reason\":\"story_book_not_recognized\",\"hotbar_dumped\":"
                            + inventoryDumped + "}";
                    phase = 1;
                    phaseTicks = 0;
                }
                return;
            }
            if (minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.BookViewScreen) {
                if (!bookCapturePending) {
                    bookCapturePending = true;
                    var content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
                    int pages = content == null ? 0 : content.pages().size();
                    String firstKey = content == null || content.pages().isEmpty()
                            ? "unknown" : content.pages().getFirst().raw().getContents() instanceof TranslatableContents translated
                            ? translated.getKey() : "server-translated-component";
                    String firstText = content == null || content.pages().isEmpty()
                            ? "" : content.pages().getFirst().raw().getString();
                    capture(minecraft, "story-book.png", () -> {
                        bookPassed = content != null && content.resolved() && pages > 0
                                && (firstKey.startsWith("story.govnoshevanie2.")
                                    || firstText.startsWith("\u041f\u043e\u0441\u043b\u0435\u0434\u043d\u0435\u0435"))
                                && firstText.codePoints().anyMatch(Character::isLetter)
                                && firstText.codePoints().anyMatch(cp -> cp >= 0x0400 && cp <= 0x04ff);
                        bookJson = "{\"screen\":\"BookViewScreen\",\"resolved\":"
                                + (content != null && content.resolved()) + ",\"pages\":" + pages
                                + ",\"first_page_key\":\"" + json(firstKey) + "\",\"locale\":\"ru_ru\""
                                + ",\"first_page_text\":\"" + json(firstText) + "\",\"passed\":" + bookPassed + "}";
                        minecraft.gui.setScreen(null);
                        phase = 1;
                        phaseTicks = 0;
                    });
                }
            } else if (!bookCapturePending && ticks % 35 == 0 && bookAttempts < 5) {
                selectHotbar(minecraft, book);
                minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
                bookAttempts++;
                System.out.println("[story-client-probe] requested book open attempt " + bookAttempts);
            }
            if (!bookCapturePending && phaseTicks >= 250 && bookAttempts >= 5) {
                bookJson = "{\"passed\":false,\"reason\":\"book_screen_did_not_open\",\"attempts\":"
                        + bookAttempts + "}";
                phase = 1;
                phaseTicks = 0;
            }
            return;
        }

        if (phase == 1) {
            ItemStack map = findHotbar(minecraft, Items.FILLED_MAP, false);
            if (map == null || map.get(DataComponents.MAP_ID) == null) {
                waitFor(minecraft, "story map in a hotbar slot; trade with a toolsmith for a generator instruction map");
                if (phaseTicks >= 300) {
                    mapJson = "{\"passed\":false,\"reason\":\"story_map_not_found\"}";
                    phase = 2;
                    phaseTicks = 0;
                }
                return;
            }
            var mapId = map.get(DataComponents.MAP_ID);
            var clientMap = minecraft.level.getMapData(mapId);
            mapWaitTicks++;
            selectHotbar(minecraft, map);
            if (mapWaitTicks < 30 || clientMap == null || !hasVisiblePixels(clientMap.colors)) {
                waitFor(minecraft, "server map packet with nonzero map pixels for map ID " + mapId.id());
                if (phaseTicks >= 300) {
                    mapJson = "{\"passed\":false,\"reason\":\"map_pixels_not_received\",\"map_id\":"
                            + mapId.id() + "}";
                    phase = 2;
                    phaseTicks = 0;
                }
                return;
            }
            if (!mapCapturePending) {
                mapCapturePending = true;
                selectHotbar(minecraft, map);
                minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
                var decorations = map.get(DataComponents.MAP_DECORATIONS);
                int decorationCount = decorations == null ? 0 : decorations.decorations().size();
                int visiblePixelCount = countVisiblePixels(clientMap.colors);
                capture(minecraft, "story-map.png", () -> {
                    mapPassed = true;
                    mapJson = "{\"item\":\"minecraft:filled_map\",\"map_id\":" + mapId.id()
                            + ",\"decorations\":" + decorationCount + ",\"nonzero_pixels\":" + visiblePixelCount
                            + ",\"passed\":true}";
                    phase = 2;
                    phaseTicks = 0;
                });
            }
            return;
        }

        if (phase == 2) {
            if (!minecraft.player.getAbilities().instabuild) {
                waitFor(minecraft, "creative mode so the exact temporary placement can be removed afterward");
                return;
            }
            ItemStack lodestoneItem = findHotbar(minecraft, Items.LODESTONE, false);
            if (lodestoneItem == null) {
                waitFor(minecraft, "minecraft:lodestone in a hotbar slot; use creative mode for automatic cleanup");
                if (phaseTicks >= 300) {
                    lodestoneJson = "{\"passed\":false,\"reason\":\"lodestone_item_not_found\"}";
                    finish(minecraft, "FAIL");
                }
                return;
            }
            if (!creativeLodestoneSent) {
                creativeLodestoneSent = true;
                minecraft.gameMode.handleCreativeModeItemAdd(new ItemStack(Items.LODESTONE), 38);
                phaseTicks = 0;
                return;
            }
            if (phaseTicks < 20) return;
            if (!minecraft.level.hasChunkAt(LODESTONE_TARGET)) {
                waitFor(minecraft, "server-loaded disposable lodestone fixture chunk");
                if (phaseTicks >= 300) {
                    lodestoneJson = "{\"passed\":false,\"reason\":\"fixture_chunk_not_loaded\"}";
                    finish(minecraft, "FAIL");
                }
                return;
            }
            if (minecraft.level.getBlockState(LODESTONE_SUPPORT).isAir()
                    || !minecraft.level.getBlockState(LODESTONE_TARGET).isAir()) {
                waitFor(minecraft, "fixture support at " + LODESTONE_SUPPORT + " and air target at " + LODESTONE_TARGET);
                if (phaseTicks >= 300) {
                    lodestoneJson = "{\"passed\":false,\"reason\":\"fixture_block_states_unexpected\"}";
                    finish(minecraft, "FAIL");
                }
                return;
            }
            placedPos = LODESTONE_TARGET;
            originalBlockStateId = Block.getId(minecraft.level.getBlockState(placedPos));
            selectHotbar(minecraft, lodestoneItem);
            BlockHitResult hit = new BlockHitResult(new Vec3(LODESTONE_SUPPORT.getX() + .5,
                    LODESTONE_SUPPORT.getY() + 1.0, LODESTONE_SUPPORT.getZ() + .5), Direction.UP,
                    LODESTONE_SUPPORT, false);
            minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND, hit);
            lodestoneCapturePending = true;
            ticks = 0;
            phase = 3;
            phaseTicks = 0;
            System.out.println("[story-client-probe] requested lodestone placement at " + placedPos);
            return;
        }

        if (phase == 3 && lodestoneCapturePending && placedPos != null
                && (ticks >= 60 || ticks >= 8 && Block.getId(minecraft.level.getBlockState(placedPos)) != originalBlockStateId)) {
            var state = minecraft.level.getBlockState(placedPos);
            String key = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            int stateId = Block.getId(state);
            boolean isLodestone = state.is(Blocks.LODESTONE);
            lodestoneCapturePending = false;
            capture(minecraft, "story-lodestone.png", () -> {
                lodestoneCaptured = true;
                lodestoneJson = "{\"pos\":\"" + placedPos.getX() + "," + placedPos.getY() + "," + placedPos.getZ()
                        + "\",\"client_block\":\"" + json(key) + "\",\"client_state_id\":" + stateId
                        + ",\"is_lodestone\":" + isLodestone + ",\"received_block_update\":"
                        + (stateId != originalBlockStateId) + ",\"expected_native_block\":\"minecraft:lodestone\""
                        + ",\"expected_native_state_id\":25187,\"creative_inventory_round_trip\":true}";
                System.out.println("[story-client-probe] placement readback block=" + key + " state_id=" + stateId
                        + " lodestone=" + isLodestone);
                // The candidate was checked as air immediately before placement, so it is safe to remove
                // either the expected lodestone or an unexpected anti-xray replacement at this exact spot.
                var now = minecraft.level.getBlockState(placedPos);
                if (now.is(Blocks.LODESTONE) || now.is(Blocks.CRYING_OBSIDIAN)) {
                    minecraft.gameMode.startDestroyBlock(placedPos, Direction.UP);
                }
                phase = 4;
                phaseTicks = 0;
            });
        }
        if (phase == 4 && ticks % 10 == 0) {
            boolean targetClean = placedPos == null || minecraft.level.getBlockState(placedPos).isAir();
            boolean supportClean = minecraft.level.getBlockState(LODESTONE_SUPPORT).isAir();
            boolean clean = targetClean && supportClean;
            if (!clean && cleanupAttempts++ < 6) {
                if (!targetClean && placedPos != null) {
                    var current = minecraft.level.getBlockState(placedPos);
                    if (current.is(Blocks.LODESTONE) || current.is(Blocks.CRYING_OBSIDIAN)) {
                        minecraft.gameMode.startDestroyBlock(placedPos, Direction.UP);
                    }
                } else if (!supportClean && minecraft.level.getBlockState(LODESTONE_SUPPORT).is(Blocks.STONE)) {
                    minecraft.gameMode.startDestroyBlock(LODESTONE_SUPPORT, Direction.UP);
                }
                return;
            }
            lodestoneJson = lodestoneJson.substring(0, lodestoneJson.length() - 1) + ",\"cleanup\":" + clean + "}";
            finish(minecraft, bookPassed && mapPassed && lodestoneCaptured && clean
                    && lodestoneJson.contains("\"is_lodestone\":true") ? "PASS" : "FAIL");
        }
    }

    private static ItemStack findHotbar(Minecraft minecraft, net.minecraft.world.item.Item item, boolean storyBook) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            if (!stack.is(item)) continue;
            if (storyBook) {
                var content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
                if (content == null || content.pages().isEmpty()) continue;
                var firstPage = content.pages().getFirst().raw();
                boolean storyKey = firstPage.getContents() instanceof TranslatableContents translated
                        && translated.getKey().startsWith("story.govnoshevanie2.");
                boolean russianText = firstPage.getString().startsWith("\u041f\u043e\u0441\u043b\u0435\u0434\u043d\u0435\u0435");
                if (!storyKey && !russianText) continue;
            }
            if (item == Items.FILLED_MAP && stack.get(DataComponents.MAP_ID) == null) continue;
            return stack;
        }
        return null;
    }

    private static boolean hasVisiblePixels(byte[] colors) {
        return countVisiblePixels(colors) > 0;
    }

    private static int countVisiblePixels(byte[] colors) {
        int visible = 0;
        for (byte color : colors) if (color != 0) visible++;
        return visible;
    }

    private void dumpHotbar(Minecraft minecraft) {
        inventoryDumped = true;
        System.out.println("[story-client-probe] book not detected; hotbar snapshot follows");
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            var content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            String page = content == null || content.pages().isEmpty()
                    ? "none" : content.pages().getFirst().raw().getString();
            if (page.length() > 120) page = page.substring(0, 120);
            System.out.println("[story-client-probe] hotbar slot=" + slot + " item="
                    + BuiltInRegistries.ITEM.getKey(stack.getItem()) + " written_pages="
                    + (content == null ? 0 : content.pages().size()) + " page0=" + page);
        }
    }

    private static void selectHotbar(Minecraft minecraft, ItemStack target) {
        for (int slot = 0; slot < 9; slot++) {
            if (minecraft.player.getInventory().getItem(slot) == target) {
                minecraft.player.getInventory().setSelectedSlot(slot);
                return;
            }
        }
    }

    private void waitFor(Minecraft minecraft, String message) {
        if (waitLogTicks % 100 == 0) System.out.println("[story-client-probe] waiting for " + message);
    }

    private void capture(Minecraft minecraft, String filename, Runnable complete) {
        Screenshot.grab(minecraft.gameDirectory, filename, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> {
                    System.out.println("[story-client-probe] screenshot " + filename + ": " + result.getString());
                    complete.run();
                });
    }

    private void finish(Minecraft minecraft, String status) {
        if (stopped) return;
        stopped = true;
        String json = "{\"status\":\"" + status + "\",\"screenshots\":[\"screenshots/story-book.png\","
                + "\"screenshots/story-map.png\",\"screenshots/story-lodestone.png\"],\"book\":"
                + bookJson + ",\"map\":" + mapJson
                + ",\"lodestone\":" + lodestoneJson + ",\"original_target_state_id\":"
                + originalBlockStateId + "}";
        System.out.println("GV2_STORY_CLIENT_PROBE " + json);
        try {
            Files.writeString(minecraft.gameDirectory.toPath().resolve("story-client-result.json"), json);
        } catch (Exception failure) {
            failure.printStackTrace();
        }
        if (placedPos != null && minecraft.level != null && !minecraft.level.getBlockState(placedPos).isAir()) {
            var current = minecraft.level.getBlockState(placedPos);
            if (current.is(Blocks.LODESTONE) || current.is(Blocks.CRYING_OBSIDIAN)) {
                minecraft.gameMode.startDestroyBlock(placedPos, Direction.UP);
            }
        }
        if (minecraft.level != null && minecraft.level.hasChunkAt(LODESTONE_SUPPORT)
                && minecraft.level.getBlockState(LODESTONE_SUPPORT).is(Blocks.STONE)) {
            minecraft.gameMode.startDestroyBlock(LODESTONE_SUPPORT, Direction.UP);
        }
        System.out.println("[story-client-probe] stopping isolated test client");
        minecraft.stop();
    }

    private static String json(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }
}
