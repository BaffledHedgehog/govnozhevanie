package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.core.component.DataComponents;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Supplies a transient native chest and records server-authoritative click results. */
public final class FimozClientFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2FimozTest";
    private static final int CAPACITY_ITEMS = 256;
    private static final List<Item> DISTINCT_ITEMS = List.of(Items.DIRT, Items.COBBLESTONE,
            Items.SAND, Items.GRAVEL, Items.OAK_PLANKS, Items.STICK, Items.COAL,
            Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND, Items.EMERALD,
            Items.GLASS, Items.FLINT);
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private final Set<Integer> observedContents = new LinkedHashSet<>();
    private final Set<java.util.UUID> oldDrops = new LinkedHashSet<>();
    private SimpleContainer chest;
    private ChestMenu openedMenu;
    private ServerPlayer player;
    private Path work;
    private int age;
    private boolean done, rejectionRecorded, loadingPassed, loadingFull;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }

    private void tick(MinecraftServer server) {
        if (done) return;
        if (work == null) {
            String configured = System.getProperty("gv2.fimozWork");
            if (configured == null || configured.isBlank()) {
                finish("FAIL", "missing gv2.fimozWork");
                return;
            }
            work = Path.of(configured);
        }
        if (++age > 1200) { finish("FAIL", "fixture_timeout"); return; }
        if (player == null) {
            player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (player == null) return;
            age = 0;
            player.closeContainer();
            player.setGameMode(GameType.CREATIVE);
            player.setNoGravity(true);
            player.setHealth(20.0f);
            player.getInventory().clearContent();
            oldDrops.clear();
            for (ItemEntity entity : player.level().getEntitiesOfClass(ItemEntity.class,
                    player.getBoundingBox().inflate(8), ignored -> true)) oldDrops.add(entity.getUUID());
            player.getInventory().setItem(0,new ItemStack(Content.FIMOZ));
            for(int i=1;i<=4;i++)player.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            player.getInventory().setItem(5,new ItemStack(Items.STONE));
            player.getInventory().setSelectedSlot(0);player.inventoryMenu.broadcastFullState();
            return;
        }
        if(!loadingPassed){
            if(player.containerMenu instanceof FimozLoadingMenu){
                checks.put("creative_shift_use_opened_native_tray",true);
                var cursor=player.containerMenu.getCarried();
                if(cursor.is(Content.FIMOZ) && count(cursor.getOrDefault(DataComponents.BUNDLE_CONTENTS,BundleContents.EMPTY))==256)loadingFull=true;
            }
            if(!Files.exists(work.resolve("fimoz-loading-closed.flag")))return;
            int contained=0,bundles=0,loose=0;
            for(int i=0;i<player.getInventory().getContainerSize();i++){
                var item=player.getInventory().getItem(i);
                if(item.is(Content.FIMOZ)){bundles+=item.getCount();contained+=count(item.getOrDefault(DataComponents.BUNDLE_CONTENTS,BundleContents.EMPTY));}
                if(item.is(Items.STONE))loose+=item.getCount();
            }
            if(contained!=256 || bundles!=1 || loose!=1 || !loadingFull){finish("FAIL","creative_loading_tray_conservation");return;}
            checks.put("creative_shift_use_loaded_256_and_returned_exactly_once",true);loadingPassed=true;
            player.getInventory().clearContent();chest = new SimpleContainer(27);
            prepareChest(chest);
            player.openMenu(new SimpleMenuProvider((id, inventory, ignored) -> {
                openedMenu = ChestMenu.threeRows(id, inventory, chest);
                return openedMenu;
            }, Component.translatable("container.chest")));
            System.out.println("[fimoz-client-fixture] opened native click-test chest for " + PLAYER_NAME);
            return;
        }

        if (player.isRemoved() || player.level() != server.overworld()) return;
        if (player.containerMenu == openedMenu && openedMenu != null) recordCursorContents();
        if (!rejectionRecorded && Files.exists(work.resolve("fimoz-reject-attempted.flag")))
            recordRejection();
        if (Files.exists(work.resolve("fimoz-extraction-attempted.flag"))) {
            if (player.gameMode() != GameType.SURVIVAL) player.setGameMode(GameType.SURVIVAL);
            if (recordExtraction()) return;
            if (age > 600) finish("FAIL", "server_did_not_observe_native_extraction");
        }
    }

    private void recordCursorContents() {
        ItemStack cursor = openedMenu.getCarried();
        if (!cursor.is(Content.FIMOZ)) return;
        int total = count(cursor.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));
        observedContents.add(total);
        checks.put("cursor_contents", total);
        checks.put("cursor_fullness", BundleItem.getFullnessDisplay(cursor));
        if (total == CAPACITY_ITEMS) {
            var contents = cursor.get(DataComponents.BUNDLE_CONTENTS);
            checks.put("server_full_entry_count", contents.items().size());
            checks.put("server_fullness", BundleItem.getFullnessDisplay(cursor));
            checks.put("server_visible_rows", BundleItem.getNumberOfItemsToShow(cursor));
        }
    }

    private void recordRejection() {
        ItemStack cursor = openedMenu == null ? ItemStack.EMPTY : openedMenu.getCarried();
        boolean heldFull = cursor.is(Content.FIMOZ)
                && count(cursor.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY)) == CAPACITY_ITEMS;
        boolean rejectedRemains = chest.getItem(18).is(Items.STONE) && chest.getItem(18).getCount() == 1;
        checks.put("server_rejected_257th", heldFull && rejectedRemains);
        checks.put("server_rejection_source_count", chest.getItem(18).getCount());
        rejectionRecorded = heldFull && rejectedRemains;
        if (rejectionRecorded) {
            try { Files.writeString(work.resolve("fimoz-rejection-ack.flag"), "server-confirmed"); }
            catch (Exception failure) { throw new RuntimeException(failure); }
        }
    }

    private boolean recordExtraction() {
        ItemStack held = player.getMainHandItem();
        if (!held.is(Content.FIMOZ)) return false;
        int remaining = count(held.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));
        if (remaining >= CAPACITY_ITEMS) return false;

        int output = inventoryOutputCount();
        List<ItemEntity> drops = nearbyNewDrops();
        int dropped = drops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        int stock = 0;
        for (int slot = 1; slot <= 18; slot++) stock += chest.getItem(slot).getCount();
        boolean conserved = remaining + output + dropped + stock == 257;
        boolean inputsConsumed = stock == 1 && chest.getItem(18).is(Items.STONE)
                && chest.getItem(18).getCount() == 1;
        List<Integer> expectedClientTotals = new ArrayList<>(List.of(64, 128, 192));
        for (int total = 243; total <= 256; total++) expectedClientTotals.add(total);
        boolean clickMilestones = observedContents.containsAll(expectedClientTotals);
        boolean rejected = Boolean.TRUE.equals(checks.get("server_rejected_257th"));
        checks.put("server_extracted_item_count", 256 - remaining);
        checks.put("server_extracted_output_count", output + dropped);
        checks.put("server_remaining_contents", remaining);
        checks.put("server_rejection_persisted", rejected);
        checks.put("server_consumed_all_accepted_inputs", inputsConsumed);
        checks.put("server_item_conservation", conserved);
        checks.put("server_click_milestones", clickMilestones);
        checks.put("server_expected_click_totals", expectedClientTotals);
        checks.put("server_observed_contents", observedContents.stream().sorted().toList());
        for (ItemEntity entity : drops) entity.discard();

        boolean fullView = ((Number) checks.getOrDefault("server_fullness", -1f)).floatValue() >= .999f
                && ((Number) checks.getOrDefault("server_visible_rows", 0)).intValue() == 8
                && ((Number) checks.getOrDefault("server_full_entry_count", 0)).intValue() > 12;
        checks.put("server_full_12_row_view", fullView);
        boolean pass = conserved && inputsConsumed && clickMilestones && rejected
                && fullView && 256 - remaining > 0 && output + dropped == 256 - remaining;
        finish(pass ? "PASS" : "FAIL", pass ? "completed" : "server_authoritative_assertions_failed");
        return true;
    }

    private int inventoryOutputCount() {
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (isSourceItem(stack.getItem())) total += stack.getCount();
        }
        return total;
    }

    private List<ItemEntity> nearbyNewDrops() {
        return player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(8),
                entity -> !oldDrops.contains(entity.getUUID()) && isSourceItem(entity.getItem().getItem()));
    }

    private static boolean isSourceItem(Item item) {
        return item == Items.STONE || DISTINCT_ITEMS.contains(item);
    }

    private static int count(BundleContents contents) {
        return contents.items().stream().mapToInt(row -> row.count()).sum();
    }

    private static void prepareChest(SimpleContainer chest) {
        chest.setItem(0, new ItemStack(Content.FIMOZ));
        chest.setItem(1, new ItemStack(Items.STONE, 64));
        chest.setItem(2, new ItemStack(Items.STONE, 64));
        chest.setItem(3, new ItemStack(Items.STONE, 64));
        chest.setItem(4, new ItemStack(Items.STONE, 51));
        for (int i = 0; i < DISTINCT_ITEMS.size(); i++)
            chest.setItem(5 + i, new ItemStack(DISTINCT_ITEMS.get(i)));
        chest.setItem(18, new ItemStack(Items.STONE)); // The attempted 257th item.
    }

    private void finish(String status, String reason) {
        if (done) return;
        done = true;
        checks.put("status", status);
        checks.put("reason", reason);
        try {
            Files.createDirectories(work);
            Files.writeString(work.resolve("fimoz-server-result.json"), new Gson().toJson(checks));
        } catch (Exception failure) { throw new RuntimeException(failure); }
        System.out.println("GV2_FIMOZ_SERVER " + new Gson().toJson(checks));
    }
    private void cleanup() {
        if (player != null) {
            for (ItemEntity entity : nearbyNewDrops()) entity.discard();
            player.closeContainer();
            player.getInventory().clearContent();
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(false);
        }
    }
}
