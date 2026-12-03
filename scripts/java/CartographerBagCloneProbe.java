package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Native storage/inventory checks for cartographer bag cloning. */
public final class CartographerBagCloneProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private boolean done;
    private int ticks;

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < 40) return;
            done = true;
            String status = "PASS";
            String error = null;
            ServerPlayer actor = null;
            try {
                actor = ProbeActors.create(server.overworld(),
                        new GameProfile(UUID.randomUUID(), "GV2BagClone"));
                run(server, actor);
            } catch (Throwable failure) {
                status = "FAIL";
                error = failure.toString();
                failure.printStackTrace();
            } finally {
                if (actor != null) actor.discard();
                try {
                    Path report = Path.of(System.getProperty("gv2.bagCloneWork"));
                    Files.createDirectories(report.getParent());
                    var result = new java.util.LinkedHashMap<String, Object>();
                    result.put("status", status);
                    result.put("checks", checks);
                    if (error != null) result.put("error", error);
                    Files.writeString(report, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
                } catch (Exception outputFailure) {
                    outputFailure.printStackTrace();
                }
                if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
            }
        });
    }

    private void run(MinecraftServer server, ServerPlayer player) {
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
        require(nether != null, "nether level exists");

        ItemStack full = map(overworld, 0, 0, 0);
        full.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("clone metadata"));
        full.set(DataComponents.MAX_STACK_SIZE, 64);
        full.setCount(64);
        int sourceId = full.get(DataComponents.MAP_ID).id();

        UUID bag = UUID.randomUUID();
        CartographerBags.Storage storage = CartographerBags.storage(overworld, bag);
        storage.set(0, full);
        storage.set(1, map(overworld, 128, 0, 1));
        CartographerBags.storage(nether, bag).set(2, map(nether, 256, 0, 0));
        storage = CartographerBags.storage(overworld, bag);
        ItemStack sameIdOtherComponents = full.copy();
        sameIdOtherComponents.set(DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("other stack metadata"));
        storage.set(3, sameIdOtherComponents);

        player.getInventory().clearContent();
        player.getInventory().setItem(9, new ItemStack(Items.MAP));
        ItemStack cursor = new ItemStack(Items.DIAMOND, 5);
        player.containerMenu.setCarried(cursor);
        require(storage.cloneAllMaps(player, 0) == 1,
                "one clone per unique map ID despite duplicate storage entries");
        require(player.getInventory().getItem(9).isEmpty(), "one empty vanilla map is consumed");
        require(player.containerMenu.getCarried().is(Items.DIAMOND)
                        && player.containerMenu.getCarried().getCount() == 5,
                "cursor stack remains unchanged");
        ItemStack overflowClone = storage.get(4);
        require(full.getCount() == 64 && overflowClone.getCount() == 1,
                "full stack of 64 remains intact and clone uses a new free storage slot");
        require(overflowClone.get(DataComponents.MAP_ID).id() == sourceId
                        && ItemStack.isSameItemSameComponents(overflowClone, full.copyWithCount(1)),
                "overflow clone preserves map ID and all item components");
        require(storage.get(1).getCount() == 1 && storage.get(2).getCount() == 1,
                "different scale and dimension maps are unchanged");

        player.getInventory().clearContent();
        player.getInventory().setItem(9, new ItemStack(Items.MAP, 2));
        require(storage.cloneAllMaps(player, 0) == 1,
                "repeated clone consumes one empty map for the unique ID");
        require(storage.get(4).getCount() == 2 && storage.get(0).getCount() == 64,
                "repeated clone increments matching metadata stack by one, without growing the full source");
        require(player.getInventory().getItem(9).getCount() == 1,
                "second operation consumes exactly one map");

        UUID insufficientBag = UUID.randomUUID();
        CartographerBags.Storage insufficient = CartographerBags.storage(overworld, insufficientBag);
        insufficient.set(0, map(overworld, 512, 0, 0));
        insufficient.set(1, map(overworld, 640, 0, 0));
        player.getInventory().clearContent();
        player.getInventory().setItem(9, new ItemStack(Items.MAP));
        int beforeFirst = insufficient.get(0).getCount();
        int beforeSecond = insufficient.get(1).getCount();
        require(insufficient.cloneAllMaps(player, 0) == -1,
                "insufficient empty maps reject a multi-map clone operation");
        require(player.getInventory().getItem(9).getCount() == 1
                        && insufficient.get(0).getCount() == beforeFirst
                        && insufficient.get(1).getCount() == beforeSecond,
                "insufficient operation changes neither inventory nor bag storage");
        require(player.containerMenu.getCarried().is(Items.DIAMOND)
                        && player.containerMenu.getCarried().getCount() == 5,
                "failed operation also preserves cursor");

        checkMenuClicks(server, player);
        for (long slot : List.of(0L, 1L, 2L, 3L, 4L)) storage.take(slot);
        insufficient.take(0);
        insufficient.take(1);
    }

    private void checkMenuClicks(MinecraftServer server, ServerPlayer player) {
        ServerLevel level = server.overworld();
        player.getInventory().clearContent();
        ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
        UUID bagId = CartographerBags.ensureId(bag);
        player.getInventory().setItem(0, bag);
        CartographerBags.Storage storage = CartographerBags.storage(level, bagId);
        storage.set(0, map(level, 1024, 0, 0));
        storage.set(1, map(level, 1152, 0, 0));
        storage.set(2, map(level, 1280, 0, 1));

        CartographerBagMenu menu = new CartographerBagMenu(91, player, bag, 0, bagId, storage);
        player.containerMenu = menu;
        menu.setCarried(new ItemStack(Items.DIAMOND, 5));
        require(menu.getSlot(47).getItem().is(Items.FILLED_MAP)
                        && menu.getSlot(47).getItem().getCount() == 1
                        && !menu.getSlot(47).mayPickup(player),
                "clone control renders as a single native filled-map icon");
        player.getInventory().setItem(9, new ItemStack(Items.MAP, 2));

        menu.clicked(47, 0, ContainerInput.QUICK_MOVE, player);
        menu.clicked(47, 0, ContainerInput.CLONE, player);
        menu.clicked(47, 0, ContainerInput.SWAP, player);
        require(player.getInventory().getItem(9).getCount() == 2
                        && storage.get(0).getCount() == 1 && storage.get(1).getCount() == 1,
                "quick-move, clone and hotbar-swap cannot take or activate the control");

        ServerPlayer stranger = ProbeActors.create(level,
                new GameProfile(UUID.randomUUID(), "GV2BagCloneOther"));
        try {
            menu.clicked(47, 0, ContainerInput.PICKUP, stranger);
            require(storage.get(0).getCount() == 1 && player.getInventory().getItem(9).getCount() == 2,
                    "another player cannot activate the owner's clone control");
        } finally {
            stranger.discard();
        }

        player.containerMenu = player.inventoryMenu;
        menu.clicked(47, 0, ContainerInput.PICKUP, player);
        require(storage.get(0).getCount() == 1 && player.getInventory().getItem(9).getCount() == 2,
                "an inactive menu cannot clone maps");
        player.containerMenu = menu;

        player.getInventory().setItem(9, new ItemStack(Items.MAP));
        menu.clicked(47, 0, ContainerInput.PICKUP, player);
        require(player.getInventory().getItem(9).getCount() == 1
                        && storage.get(0).getCount() == 1 && storage.get(1).getCount() == 1
                        && storage.get(2).getCount() == 1
                        && menu.getCarried().is(Items.DIAMOND) && menu.getCarried().getCount() == 5,
                "insufficient-map GUI click leaves inventory, bag and cursor unchanged");

        player.getInventory().setItem(9, new ItemStack(Items.MAP, 2));
        menu.clicked(47, 0, ContainerInput.PICKUP, player);
        require(player.getInventory().getItem(9).isEmpty()
                        && storage.get(0).getCount() == 2 && storage.get(1).getCount() == 2
                        && storage.get(2).getCount() == 1,
                "valid button click clones exactly the two current-scale, current-dimension maps");
        require(menu.getCarried().is(Items.DIAMOND) && menu.getCarried().getCount() == 5
                        && menu.getSlot(47).getItem().is(Items.FILLED_MAP),
                "successful clone keeps cursor intact and leaves control icon in its slot");

        player.containerMenu = player.inventoryMenu;
        player.getInventory().clearContent();
        storage.take(0);
        storage.take(1);
        storage.take(2);
    }

    private static ItemStack map(ServerLevel level, int x, int z, int scale) {
        return MapItem.create(level, x, z, (byte) scale, true, false);
    }

    private void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
        checks.add(message);
    }
}
