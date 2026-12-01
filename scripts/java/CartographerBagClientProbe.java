package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.maps.MapId;
import java.nio.file.*;
import java.util.*;

/** Actual vanilla protocol clicks, selected map rendering, scale change and private grid lifetime. */
public final class CartographerBagClientProbe implements ClientModInitializer {
    private int ticks, phase, age;
    private boolean done, authenticated;
    private int mapSeenAt = -1;
    private int beforeItems;
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private Path work;
    private final long started = System.currentTimeMillis();

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft mc) {
        if (done) return;
        if (++ticks > 1800) { finish(mc, "FAIL", "timeout at " + phase); return; }
        var server = mc.getCurrentServer(); if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.overlay() != null) return;
        if (work == null) work = mc.gameDirectory.toPath().getParent();
        if (!authenticated) { mc.player.connection.sendCommand("login gv2-isolated-render"); authenticated = true; }
        mc.options.keyUp.setDown(false); mc.player.setYRot(0); mc.player.setXRot(0); mc.player.setOldRot();
        age++;
        try {
            Path ready = work.resolve("bag-render-ready.json");
            if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < started || age < 20) return;
            JsonObject info = JsonParser.parseString(Files.readString(ready)).getAsJsonObject();
            var menu = mc.player.containerMenu;
            switch (phase) {
                case 0 -> {
                    MapId id = mc.player.getMainHandItem().get(DataComponents.MAP_ID);
                    if (id == null || !mc.player.getMainHandItem().is(Items.FILLED_MAP) || mc.level.getMapData(id) == null) return;
                    if (mapSeenAt < 0) mapSeenAt = ticks;
                    if (ticks - mapSeenAt < 16) return;
                    require(id.id() == info.get("map0").getAsInt(), "bag renders the current-chunk native map with actual raster data");
                    shot(mc, "cartographer-bag-held.png");
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND); next();
                }
                case 1 -> {
                    if (!(mc.gui.screen() instanceof AbstractContainerScreen<?>) || menu.slots.size() != 90 || !menu.getSlot(0).hasItem()) return;
                    require(menu.getSlot(45).hasItem() && menu.getSlot(53).hasItem(), "native six-row GUI has both bottom-corner arrows");
                    shot(mc, "cartographer-bag-page1.png"); click(mc, 53, ContainerInput.PICKUP); next();
                }
                case 2 -> {
                    MapId id = menu.getSlot(0).getItem().get(DataComponents.MAP_ID);
                    if (id == null || id.id() != info.get("map1").getAsInt()) return;
                    require(menu.getCarried().isEmpty(), "page button cannot be stolen");
                    shot(mc, "cartographer-bag-page2.png"); click(mc, 45, ContainerInput.PICKUP); next();
                }
                case 3 -> {
                    require(menu.getSlot(0).getItem().get(DataComponents.MAP_ID).id() == info.get("map0").getAsInt(), "previous button restores the original map page");
                    click(mc, 0, ContainerInput.QUICK_MOVE); next();
                }
                case 4 -> {
                    require(menu.getSlot(0).getItem().isEmpty() && menu.getSlot(89).getItem().is(Items.FILLED_MAP), "native shift-click extracts exactly one map into inventory");
                    click(mc, 89, ContainerInput.QUICK_MOVE); next();
                }
                case 5 -> {
                    require(menu.getSlot(0).getItem().is(Items.FILLED_MAP) && menu.getSlot(89).getItem().isEmpty(), "native shift-click returns the map without a duplicate");
                    mc.player.closeContainer(); next();
                }
                case 6 -> {
                    require(mc.player.getMainHandItem().is(Items.FILLED_MAP), "bag resumes in-hand map rendering after closing");
                    mc.options.keyShift.setDown(true); next();
                }
                case 7 -> { mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND); next(); }
                case 8 -> {
                    MapId id = mc.player.getMainHandItem().get(DataComponents.MAP_ID);
                    require(id != null && id.id() == info.get("map1").getAsInt() && mc.gui.screen() == null, "sneak-use selects scale 1 without opening the GUI");
                    shot(mc, "cartographer-bag-scale1.png");
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); next();
                }
                case 9 -> {
                    if (frames(mc) < 4) return;
                    require(frames(mc) == 4, "sneak-air-attack displays the four-map shared grid");
                    var positions = new ArrayList<String>();
                    for (var entity : mc.level.entitiesForRendering()) if (entity instanceof ItemFrame frame)
                        positions.add(frame.position() + " facing=" + frame.getDirection() + " map=" + frame.getItem().get(DataComponents.MAP_ID));
                    require(positions.stream().map(p -> p.substring(0, p.indexOf(" facing="))).distinct().count() == 4,
                            "preview frames occupy four distinct world positions");
                    checks.put("preview_frame_positions", positions);
                    shot(mc, "cartographer-bag-grid.png");
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); next();
                }
                case 10 -> {
                    require(frames(mc) == 0, "second sneak attack removes the grid");
                    phase = 100; age = 0;
                }
                case 100 -> {
                    mc.player.setXRot(90); mc.player.setOldRot();
                    if (age < 12) return;
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); next();
                }
                case 101 -> {
                    mc.player.setXRot(90); mc.player.setOldRot();
                    if (frames(mc) < 4 || age < 20) return;
                    checkHorizontalGrid(mc, net.minecraft.core.Direction.UP);
                    shot(mc, "cartographer-bag-floor.png");
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); next();
                }
                case 102 -> {
                    mc.player.setXRot(-90); mc.player.setOldRot();
                    if (frames(mc) != 0 || age < 12) return;
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); next();
                }
                case 103 -> {
                    mc.player.setXRot(-90); mc.player.setOldRot();
                    if (frames(mc) < 4 || age < 20) return;
                    checkHorizontalGrid(mc, net.minecraft.core.Direction.DOWN);
                    shot(mc, "cartographer-bag-ceiling.png");
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); next();
                }
                case 104 -> {
                    if (frames(mc) != 0 || age < 12) return;
                    mc.player.connection.send(ServerboundPunchPacket.INSTANCE); phase = 11; age = 0;
                }
                case 11 -> {
                    if (frames(mc) < 4) return;
                    Files.writeString(work.resolve("bag-client-leave"), "leave"); next();
                }
                case 12 -> {
                    if (mc.player.getX() < 15) return;
                    require(frames(mc) == 0, "moving away removes all client-only map frames");
                    mc.options.keyShift.setDown(false);
                    mc.player.getInventory().setSelectedSlot(8);
                    mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(8));
                    Files.writeString(work.resolve("bag-client-remote-preview"), "ready"); next();
                }
                case 13 -> {
                    Path remote = work.resolve("bag-remote-ready.json");
                    if (!Files.exists(remote) || Files.getLastModifiedTime(remote).toMillis() < started || frames(mc) < 2) return;
                    require(frames(mc) == 2 && mc.player.getMainHandItem().isEmpty(), "observer without a held bag sees two other owners' projections");
                    var ids = new HashSet<MapId>(); var colors = new HashSet<Integer>();
                    for (var entity : mc.level.entitiesForRendering()) if (entity instanceof ItemFrame frame) {
                        MapId id = frame.getItem().get(DataComponents.MAP_ID); ids.add(id);
                        var data = mc.level.getMapData(id); if (data == null) return;
                        colors.add(Byte.toUnsignedInt(data.colors[64 + 64 * 128]));
                    }
                    var expected = JsonParser.parseString(Files.readString(remote)).getAsJsonArray();
                    require(ids.size() == 2 && colors.contains(expected.get(0).getAsInt()) && colors.contains(expected.get(1).getAsInt()),
                            "concurrent projections have distinct map IDs and retain both raster colors");
                    beforeItems = inventoryCount(mc);
                    var frame = java.util.stream.StreamSupport.stream(mc.level.entitiesForRendering().spliterator(), false)
                            .filter(ItemFrame.class::isInstance).map(ItemFrame.class::cast).findFirst().orElseThrow();
                    mc.gameMode.attack(mc.player, frame);
                    mc.gameMode.interact(mc.player, frame, new net.minecraft.world.phys.EntityHitResult(frame, frame.position()), InteractionHand.MAIN_HAND);
                    mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPickItemFromEntityPacket(frame.getId(), false));
                    shot(mc, "cartographer-bag-shared.png"); next();
                }
                case 14 -> {
                    require(frames(mc) == 2 && inventoryCount(mc) == beforeItems,
                            "attack, use and pick attempts neither remove the projection nor grant items");
                    finish(mc, "PASS", "shared observer raster and read-only interactions passed");
                }
            }
        } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
    }
    private int inventoryCount(Minecraft mc) { int n = 0; for (var stack : mc.player.getInventory()) n += stack.getCount(); return n; }
    private void checkHorizontalGrid(Minecraft mc, net.minecraft.core.Direction facing) {
        var frames = java.util.stream.StreamSupport.stream(mc.level.entitiesForRendering().spliterator(), false)
                .filter(ItemFrame.class::isInstance).map(ItemFrame.class::cast).toList();
        require(frames.size() == 4 && frames.stream().allMatch(frame -> frame.getDirection() == facing)
                        && frames.stream().map(frame -> frame.position().y).distinct().count() == 1
                        && frames.stream().map(frame -> frame.position().x).distinct().count() == 2
                        && frames.stream().map(frame -> frame.position().z).distinct().count() == 2,
                "native client renders a coplanar 2x2 " + facing + " projection");
    }
    private int frames(Minecraft mc) {
        int count = 0; for (var entity : mc.level.entitiesForRendering()) if (entity instanceof ItemFrame) count++; return count;
    }
    private void require(boolean passed, String name) { if (!passed) throw new AssertionError(name); checks.put(name, true); }
    private void next() { phase++; age = 0; }
    private void click(Minecraft mc, int slot, ContainerInput input) { mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, slot, 0, input, mc.player); }
    private void shot(Minecraft mc, String name) { Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, ignored -> {}); }
    private void finish(Minecraft mc, String status, String error) {
        if (done) return; done = true; mc.options.keyShift.setDown(false);
        checks.put("status", status); checks.put("phase", phase); checks.put("detail", error);
        try { Files.writeString(mc.gameDirectory.toPath().resolve("cartographer-bag-client.json"), new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
        catch (Exception failure) { failure.printStackTrace(); }
        mc.stop();
    }
}
