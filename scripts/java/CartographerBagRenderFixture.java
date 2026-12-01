package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.material.MapColor;
import java.nio.file.*;
import java.util.*;

/** Real-client bag/menu/map-frame fixture; no real blocks or frames are placed. */
public final class CartographerBagRenderFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork"));
    private final long started = System.currentTimeMillis();
    private ServerPlayer player;
    private int ticks;
    private double oldGravity;
    private boolean prepared, moved, remotePrepared;
    private final List<ServerPlayer> remoteOwners = new ArrayList<>();

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler.player.getGameProfile().name().equals("GV2BloomTest")) {
                player = handler.player; ticks = 0;
                oldGravity = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY).getBaseValue();
                player.setPermanentlyInvulnerable(true); player.setNoGravity(true); player.resetFallDistance();
                player.setHealth(player.getMaxHealth());
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { if (handler.player == player) cleanup(); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (fresh("bag-render-stop") || fresh("game/cartographer-bag-client.json")) { server.halt(false); return; }
                if (player == null || player.isRemoved()) return;
                if (!prepared && ++ticks >= 60) prepare();
                if (prepared && !moved && fresh("bag-client-leave")) {
                    moved = true;
                    player.teleportTo(player.level(), 20.5, 100, -6.5, Set.of(), 0, 0, true);
                }
                if (moved && !remotePrepared && fresh("bag-client-remote-preview")) prepareRemote();
            } catch (Throwable failure) { failure.printStackTrace(); server.halt(false); }
        });
    }
    private void prepare() throws Exception {
        player.setGameMode(GameType.SURVIVAL);
        player.setHealth(player.getMaxHealth()); player.setNoGravity(true);
        player.getAbilities().flying = false; player.onUpdateAbilities();
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
        player.teleportTo(player.level(), .5, 100, -6.5, Set.of(), 0, 0, true);
        player.getInventory().clearContent();
        ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
        UUID id = CartographerBags.ensureId(bag);
        var storage = CartographerBags.storage(player.level(), id);
        var result = new LinkedHashMap<String, Object>();
        for (int scale = 0; scale <= 1; scale++) for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) {
            ItemStack map = MapItem.create(player.level(), x * (128 << scale), z * (128 << scale), (byte) scale, true, false);
            var data = MapItem.getSavedData(map, player.level());
            MapColor base = (x + z * 2) == 0 ? MapColor.COLOR_RED : (x + z * 2) == 1 ? MapColor.COLOR_BLUE
                    : (x + z * 2) == 2 ? MapColor.COLOR_GREEN : MapColor.COLOR_YELLOW;
            for (int row = 0; row < 128; row++) for (int column = 0; column < 128; column++)
                data.setColor(column, row, base.getPackedId(((column / 16 + row / 16) & 1) == 0
                        ? MapColor.Brightness.NORMAL : MapColor.Brightness.LOW));
            long slot = scale * 45L + z * 2 + x;
            storage.set(slot, map);
            if (slot == 0 || slot == 45) result.put("map" + scale, map.get(DataComponents.MAP_ID).id());
        }
        player.getInventory().setItem(0, bag); player.getInventory().setSelectedSlot(0);
        player.inventoryMenu.broadcastFullState();
        Files.writeString(WORK.resolve("bag-render-ready.json"), new GsonBuilder().create().toJson(result));
        prepared = true;
    }
    private void prepareRemote() throws Exception {
        var level = player.level();
        var gravity = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY);
        gravity.setBaseValue(0);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket(player.getId(), List.of(gravity)));
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
        var colors = List.of(MapColor.COLOR_CYAN, MapColor.COLOR_MAGENTA);
        var packed = new ArrayList<Integer>();
        for (int i = 0; i < 2; i++) {
            var owner = net.fabricmc.fabric.api.entity.FakePlayer.get(level,
                    new com.mojang.authlib.GameProfile(UUID.randomUUID(), "GV2MapOwner" + i));
            owner.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(owner);
            owner.setPos(player.getX() + i * 2 - 1, player.getY(), player.getZ() - 3); owner.setYRot(0);
            owner.setShiftKeyDown(true);
            ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
            var storage = CartographerBags.storage(level, CartographerBags.ensureId(bag));
            ItemStack map = MapItem.create(level, owner.getBlockX(), owner.getBlockZ(), (byte) 0, true, false);
            byte color = colors.get(i).getPackedId(MapColor.Brightness.NORMAL);
            Arrays.fill(MapItem.getSavedData(map, level).colors, color); packed.add(Byte.toUnsignedInt(color));
            storage.set(0, map);
            owner.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, bag);
            if (!CartographerBags.swing(owner, net.minecraft.world.InteractionHand.MAIN_HAND)) throw new AssertionError("remote preview did not open");
            remoteOwners.add(owner);
        }
        Files.writeString(WORK.resolve("bag-remote-ready.json"), new GsonBuilder().create().toJson(packed));
        remotePrepared = true;
    }
    private boolean fresh(String name) {
        try { return Files.getLastModifiedTime(WORK.resolve(name)).toMillis() >= started; }
        catch (Exception ignored) { return false; }
    }
    private void cleanup() {
        for (var owner : remoteOwners) owner.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        remoteOwners.clear();
        if (player != null) {
            player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY).setBaseValue(oldGravity);
            player.closeContainer(); player.getInventory().clearContent(); player.setNoGravity(false); player.setPermanentlyInvulnerable(false);
            player = null;
        }
    }
}
