package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Internal real-player inventory/equipment conservation checks for server-only pencil actions. */
public final class PencilUseSyncFixture implements ModInitializer {
    private record Case(Item item, InteractionHand hand, EquipmentSlot slot, Item worn, int count, boolean colored, boolean vanilla) {}
    private static final List<Case> CASES = List.of(
        new Case(Items.DIAMOND_CHESTPLATE, InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.AIR, 1, false, false),
        new Case(Items.IRON_HELMET, InteractionHand.OFF_HAND, EquipmentSlot.HEAD, Items.AIR, 1, false, false),
        new Case(Items.LEATHER_BOOTS, InteractionHand.MAIN_HAND, EquipmentSlot.FEET, Items.DIAMOND_BOOTS, 1, false, false),
        new Case(Items.DIAMOND_LEGGINGS, InteractionHand.MAIN_HAND, EquipmentSlot.LEGS, Items.IRON_LEGGINGS, 1, true, false),
        new Case(Items.SHIELD, InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.AIR, 1, false, false),
        new Case(Items.BOW, InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.AIR, 1, false, false),
        new Case(Items.POTION, InteractionHand.OFF_HAND, EquipmentSlot.CHEST, Items.AIR, 3, false, false),
        new Case(Items.ENDER_PEARL, InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.AIR, 3, false, false),
        new Case(Items.SHIELD, InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.AIR, 1, true, false),
        new Case(BuiltInRegistries.ITEM.getValue(Govnoshevanie2.id("steel_chestplate")), InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.IRON_CHESTPLATE, 1, false, false),
        new Case(Items.DIAMOND_CHESTPLATE, InteractionHand.MAIN_HAND, EquipmentSlot.CHEST, Items.AIR, 1, false, true));
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork"));
    private final Map<String,Object> checks = new LinkedHashMap<>();
    private final long started = System.currentTimeMillis();
    private ServerPlayer player;
    private long requestTime;
    private int prepared = -1;
    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler.player.getGameProfile().name().equals("GV2BloomTest")) {
                player = handler.player; player.setPermanentlyInvulnerable(true); player.setNoGravity(true);
                player.resetFallDistance(); player.setHealth(player.getMaxHealth()); player.setGameMode(GameType.SURVIVAL);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                Path stop = WORK.resolve("pencil-use-stop");
                Path result = WORK.resolve("game/pencil-use-client.json");
                if ((Files.exists(stop) && Files.getLastModifiedTime(stop).toMillis() >= started)
                        || (Files.exists(result) && Files.getLastModifiedTime(result).toMillis() >= started)) {
                    server.halt(false); return;
                }
                if (player == null) return;
                Path request = WORK.resolve("pencil-use-request.json");
                if (!Files.exists(request)) return;
                long time = Files.getLastModifiedTime(request).toMillis();
                if (time < started || time == requestTime) return;
                requestTime = time;
                var json = JsonParser.parseString(Files.readString(request)).getAsJsonObject();
                int index = json.get("case").getAsInt();
                if (json.get("verify").getAsBoolean()) verify(index); else prepare(index);
            } catch (Throwable error) {
                error.printStackTrace(); checks.put("status", "FAIL"); checks.put("error", error.toString()); writeResult(); server.halt(false);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { if (handler.player == player) cleanup(); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }
    private void prepare(int index) throws Exception {
        Case spec = CASES.get(index); prepared = index;
        player.stopUsingItem(); player.getInventory().clearContent(); player.getInventory().setSelectedSlot(0);
        for (var slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) player.setItemSlot(slot, ItemStack.EMPTY);
        ItemStack target = new ItemStack(spec.item, spec.count);
        if (spec.colored) target.set(DataComponents.CUSTOM_NAME, PencilItem.tint(target.getHoverName(), (DyeColor.RED.getTextColor() & 0xFFFFFF)));
        player.setItemInHand(spec.hand, target);
        player.setItemInHand(spec.hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                spec.vanilla ? ItemStack.EMPTY : new ItemStack(Content.PENCILS.get(DyeColor.RED)));
        player.setItemSlot(spec.slot, new ItemStack(spec.worn));
        if (spec.item == Items.BOW) player.getInventory().setItem(9, new ItemStack(Items.ARROW, 5));
        player.inventoryMenu.broadcastFullState();
        var ready = new JsonObject(); ready.addProperty("case", index); ready.addProperty("total", CASES.size());
        ItemStack wire = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(target,
                net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), player.level().registryAccess());
        ready.addProperty("item", BuiltInRegistries.ITEM.getKey(wire.getItem()).toString());
        ready.addProperty("worn", BuiltInRegistries.ITEM.getKey(spec.worn).toString());
        ready.addProperty("hand", spec.hand.name()); ready.addProperty("slot", spec.slot.name());
        ready.addProperty("count", spec.count); ready.addProperty("color", (DyeColor.RED.getTextColor() & 0xFFFFFF));
        ready.addProperty("vanilla", spec.vanilla); ready.addProperty("verified", false);
        Files.writeString(WORK.resolve("pencil-use-ready.json"), ready.toString());
    }
    private void verify(int index) throws Exception {
        if (index != prepared) throw new AssertionError("Unexpected verification case");
        Case spec = CASES.get(index);
        ItemStack held = player.getItemInHand(spec.hand), worn = player.getItemBySlot(spec.slot);
        if (spec.vanilla) require(held.isEmpty() && worn.is(spec.item) && count(spec.item) == 1, "normal armor use still equips on server");
        else {
            require(held.is(spec.item) && held.getCount() == spec.count && count(spec.item) == spec.count,
                    "server target conserved in case " + index);
            require(spec.worn == Items.AIR ? worn.isEmpty() : worn.is(spec.worn), "server equipment conserved in case " + index);
            require(held.get(DataComponents.CUSTOM_NAME).getStyle().getColor().getValue() == (DyeColor.RED.getTextColor() & 0xFFFFFF),
                    "server name tint applied in case " + index);
            require(count(Content.PENCILS.get(DyeColor.RED)) == 1 && !player.isUsingItem(), "pencil conserved and target use canceled in case " + index);
        }
        var ready = JsonParser.parseString(Files.readString(WORK.resolve("pencil-use-ready.json"))).getAsJsonObject();
        ready.addProperty("verified", true); Files.writeString(WORK.resolve("pencil-use-ready.json"), ready.toString());
        if (index == CASES.size() - 1) { checks.put("status", "PASS"); writeResult(); }
    }
    private int count(Item item) { int n = 0; for (ItemStack stack : player.getInventory()) if (stack.is(item)) n += stack.getCount(); return n; }
    private void require(boolean passed, String check) { if (!passed) throw new AssertionError(check); checks.put(check, true); }
    private void writeResult() {
        try { Files.writeString(WORK.resolve("pencil-use-server.json"), new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private void cleanup() {
        if (player != null) {
            player.stopUsingItem(); player.getInventory().clearContent(); player.setNoGravity(false); player.setPermanentlyInvulnerable(false); player = null;
        }
    }
}
