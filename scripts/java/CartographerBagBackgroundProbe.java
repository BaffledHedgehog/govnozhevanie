package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Internal real-tick check for hidden, multi-scale map drawing with bounded native work. */
public final class CartographerBagBackgroundProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<MapItemSavedData> maps = new ArrayList<>();
    private final List<ItemStack> bags = new ArrayList<>();
    private ServerPlayer player;
    private MapItemSavedData distant;
    private int[] previous;
    private int ticks, workingTicks;
    private boolean done;
    private boolean fixtureForced;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < 40) return;
            Throwable failure = null;
            try {
                ServerLevel level = server.overworld();
                if (player == null) setup(level);
                else {
                    int changed = 0;
                    for (int i = 0; i < maps.size(); i++) {
                        int hash = Arrays.hashCode(maps.get(i).colors);
                        if (hash != previous[i]) changed++;
                        previous[i] = hash;
                    }
                    if (changed > 1) throw new AssertionError("More than one map changed in a carrier tick: " + changed);
                    if (++workingTicks >= 256) {
                        require(maps.stream().allMatch(map -> {
                            for (byte color : map.colors) if (color != 0) return true;
                            return false;
                        }), "all five scales, same-cell sibling maps and a second bag draw while stowed: "
                                + maps.stream().map(map -> {
                                    int colored = 0;
                                    for (byte color : map.colors) if (color != 0) colored++;
                                    return "scale=" + map.scale + ", colors=" + colored;
                                }).toList());
                        require(Arrays.equals(distant.colors, new byte[16384]), "distant maps remain untouched");
                        require(bags.stream().noneMatch(bag -> bag.has(DataComponents.MAP_ID)),
                                "stowed bags keep their own model and never expose an in-hand map component");
                        require(player.getMainHandItem().is(Items.STICK) && player.getOffhandItem().isEmpty(),
                                "drawing works with neither hand holding a bag or map");
                        require(maps.stream().skip(1).allMatch(map ->
                                        !((dev.govnoshevanie2.mixin.CartographerBagTrackingAccess) map).gv2$mapPlayers().containsKey(player)),
                                "background-only maps retain no player packet trackers");
                        checks.add("at most one map raster changes per carrier/tick across two bags");
                        done = true;
                    }
                }
                if (!done) {
                    for (ItemStack bag : bags) Content.CARTOGRAPHER_BAG.inventoryTick(bag, level, player, null);
                }
            } catch (Throwable error) {
                failure = error; done = true; error.printStackTrace();
            }
            if (done) {
                try {
                    var report = new com.google.gson.JsonObject();
                    report.addProperty("status", failure == null ? "PASS" : "FAIL");
                    report.addProperty("real_work_ticks", workingTicks);
                    report.add("checks", new GsonBuilder().create().toJsonTree(checks));
                    if (failure != null) report.addProperty("error", failure.toString());
                    Files.writeString(Path.of(System.getProperty("gv2.bagBackgroundResult")),
                            new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
                } catch (Exception outputError) { outputError.printStackTrace(); }
                if (player != null) player.getInventory().clearContent();
                if (fixtureForced) server.overworld().setChunkForced(0, 0, false);
                server.halt(false);
            }
        });
    }

    private void setup(ServerLevel level) {
        var profile = new GameProfile(UUID.randomUUID(), "GV2BagDrawing");
        ProbeActors.create(level, profile);
        player = new ServerPlayer(level.getServer(), level, profile,
                net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
        player.setPos(8.5, 80, 8.5);
        player.getInventory().setItem(0, new ItemStack(Items.STICK));
        fixtureForced = !level.getChunkSource().getForceLoadedChunks().contains(0L);
        level.setChunkForced(0, 0, true);
        level.getChunk(0, 0); // One explicit fixture chunk; bag drawing must not load its surroundings.
        for (int i = 0; i < 2; i++) {
            ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
            bags.add(bag); player.getInventory().setItem(13 + i, bag);
            var storage = CartographerBags.storage(level, CartographerBags.ensureId(bag));
            for (int scale = 0; scale <= (i == 0 ? 4 : 0); scale++) {
                ItemStack map = MapItem.create(level, 8, 8, (byte) scale, true, false);
                maps.add(MapItem.getSavedData(map, level)); storage.set(scale, map);
            }
            if (i == 0) {
                ItemStack sibling = MapItem.create(level, 8, 8, (byte) 0, true, false);
                maps.add(MapItem.getSavedData(sibling, level)); storage.set(5, sibling);
                ItemStack far = MapItem.create(level, 100000, 100000, (byte) 0, true, false);
                distant = MapItem.getSavedData(far, level); storage.set(6, far);
            }
        }
        int loaded = level.getChunkSource().getLoadedChunksCount();
        ((MapItem) Content.CARTOGRAPHER_BAG).update(level, player, maps.getFirst());
        require(level.getChunkSource().getLoadedChunksCount() == loaded,
                "native bag terrain sampling does not load or generate surrounding chunks");
        Arrays.fill(maps.getFirst().colors, (byte) 0);
        previous = new int[maps.size()];
        for (int i = 0; i < maps.size(); i++) previous[i] = Arrays.hashCode(maps.get(i).colors);
        require(Content.CARTOGRAPHER_BAG.components().get(DataComponents.LORE).lines().size() == 8,
                "bag default lore contains every translated instruction line");
    }

    private void require(boolean value, String check) {
        if (!value) throw new AssertionError(check);
        checks.add(check);
    }
}
