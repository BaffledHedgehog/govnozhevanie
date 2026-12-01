package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.AbstractFurnaceMenu;

import java.nio.file.Files;
import java.nio.file.Path;

/** Observes vanilla-client prediction and authoritative updates for furnace quick-move clicks. */
public final class FurnaceClickSyncClientProbe implements ClientModInitializer {
    private static volatile JsonObject lastClickPacket;
    private final long startedAt = System.currentTimeMillis();
    private int ticks;
    private int phase;
    private int age;
    private int sourceSlot;
    private int expectedCount;
    private boolean authenticated,readyWritten;
    private int readyAge;
    private boolean stackLimitsChecked;
    private boolean stackLimitsPassed;
    private boolean normalPassed;
    private boolean blastPassed;
    private boolean normalServerPassed;
    private boolean blastServerPassed;
    private boolean nativeBlastCookPassed;
    private Path work;
    private JsonObject pending;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    public static void recordClickPacket(JsonObject packet) {
        lastClickPacket = packet;
    }

    private void tick(Minecraft mc) {
        if (++ticks > 2400) { finish(mc, "FAIL", "timeout phase=" + phase); return; }
        var server = mc.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.overlay() != null) return;
        if (work == null) {
            work = Path.of(System.getProperty("gv2.clickSyncWork",
                    mc.gameDirectory.toPath().getParent().resolve("furnace-click-sync").toString()));
        }
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
        }
        age++;
        try {
            if(!readyWritten && mc.gui.screen()==null && ++readyAge>=30){Files.createDirectories(work);Files.writeString(work.resolve("client-ready"),"ready");readyWritten=true;}

            if (phase == 0) {
                if (!fresh("normal-ready") || !(mc.player.containerMenu instanceof AbstractFurnaceMenu menu)) return;
                beginCase(mc, menu, "normal", 1);
                phase = 1;
                age = 0;
            } else if (phase == 1 && age >= 15) {
                finishCase(mc, "normal");
                phase = 2;
                age = 0;
            } else if (phase == 2) {
                if (!fresh("normal-server.json")) return;
                normalServerPassed = verifyServerResult("normal", 1);
                if (!normalServerPassed) {
                    finish(mc, "FAIL", "normal furnace authoritative slot counts did not match");
                    return;
                }
                if (!fresh("blast-ready") || !(mc.player.containerMenu instanceof AbstractFurnaceMenu menu)) return;
                beginCase(mc, menu, "blast", 64);
                phase = 3;
                age = 0;
            } else if (phase == 3 && age >= 15) {
                finishCase(mc, "blast");
                phase = 4;
                age = 0;
            } else if (phase == 4 && fresh("blast-server.json") && fresh("server-result.json")
                    && fresh("blast-cooking-server.json")) {
                blastServerPassed = verifyServerResult("blast", 64)
                        && JsonParser.parseString(Files.readString(work.resolve("server-result.json")))
                        .getAsJsonObject().get("status").getAsString().equals("PASS");
                JsonObject cook = JsonParser.parseString(Files.readString(work.resolve("blast-cooking-server.json")))
                        .getAsJsonObject();
                nativeBlastCookPassed = cook.get("status").getAsString().equals("PASS")
                        && cook.get("input_count").getAsInt() == 0
                        && cook.get("output_count").getAsInt() == 1
                        && cook.get("output_item").getAsString().equals("govnoshevanie2:serenotenous_orb")
                        && cook.get("world_ticks").getAsInt() >= 100;
                finish(mc, stackLimitsPassed && normalPassed && blastPassed
                        && normalServerPassed && blastServerPassed && nativeBlastCookPassed ? "PASS" : "FAIL",
                        "furnace clicks, wire limits, server counts and native blast cooking checked");
            }
        } catch (Throwable failure) {
            finish(mc, "FAIL", failure.toString());
        }
    }

    private void beginCase(Minecraft mc, AbstractFurnaceMenu menu, String name, int count) {
        if (menu.getSlot(0).hasItem()) throw new IllegalStateException(name + " furnace input was not empty");
        sourceSlot = -1;
        for (int i = 3; i < menu.slots.size(); i++) {
            if (menu.getSlot(i).hasItem()) {
                sourceSlot = i;
                break;
            }
        }
        if (sourceSlot < 0) throw new IllegalStateException(name + " ore source was missing");
        expectedCount = count;
        var source = menu.getSlot(sourceSlot).getItem();
        if (source.getCount() != count) throw new IllegalStateException(name + " source count=" + source.getCount());
        var observation = new JsonObject();
        observation.addProperty("case", name);
        observation.addProperty("menu_type", menu.getType().toString());
        observation.addProperty("source_menu_slot", sourceSlot);
        observation.addProperty("source_count_before", source.getCount());
        observation.addProperty("input_count_before", menu.getSlot(0).getItem().getCount());

        if (!stackLimitsChecked) {
            JsonObject limits = new JsonObject();
            limits.addProperty("vanilla_spyglass_count", menu.getSlot(30).getItem().getCount());
            limits.addProperty("vanilla_spyglass_max", menu.getSlot(30).getItem().getMaxStackSize());
            limits.addProperty("custom_spyglass_count", menu.getSlot(31).getItem().getCount());
            limits.addProperty("custom_spyglass_max", menu.getSlot(31).getItem().getMaxStackSize());
            limits.addProperty("passed", menu.getSlot(30).getItem().getCount() == 64
                    && menu.getSlot(30).getItem().getMaxStackSize() == 64
                    && menu.getSlot(31).getItem().getCount() == 64
                    && menu.getSlot(31).getItem().getMaxStackSize() == 64);
            stackLimitsPassed = limits.get("passed").getAsBoolean();
            observation.add("wire_stack_limits", limits);
            stackLimitsChecked = true;
        }

        lastClickPacket = null;
        mc.gameMode.handleContainerInput(menu.containerId, sourceSlot, 1, ContainerInput.QUICK_MOVE, mc.player);
        observation.addProperty("source_count_immediate", menu.getSlot(sourceSlot).getItem().getCount());
        observation.addProperty("input_count_immediate", menu.getSlot(0).getItem().getCount());
        if (lastClickPacket != null) observation.add("click_packet", lastClickPacket.deepCopy());
        else observation.addProperty("click_packet", "missing");
        pending = observation;
    }

    private void finishCase(Minecraft mc, String name) throws Exception {
        var menu = mc.player.containerMenu;
        if (!(menu instanceof AbstractFurnaceMenu)) throw new IllegalStateException(name + " furnace screen closed");
        int expectedInput = expectedCount;
        int currentSource = menu.getSlot(sourceSlot).getItem().getCount();
        int currentInput = menu.getSlot(0).getItem().getCount();
        pending.addProperty("source_count_settled", currentSource);
        pending.addProperty("input_count_settled", currentInput);
        boolean pass = currentSource == 0 && currentInput == expectedInput;
        pending.addProperty("settled_passed", pass);
        if ("normal".equals(name)) normalPassed = pass;
        else blastPassed = pass;
        write(name + "-client.json", pending);
        write(name + "-done", "done");
    }

    private boolean verifyServerResult(String name, int expected) throws Exception {
        JsonObject server = JsonParser.parseString(Files.readString(work.resolve(name + "-server.json")))
                .getAsJsonObject();
        int input = server.get("input_count").getAsInt();
        int inventory = server.get("player_count").getAsInt();
        return server.get("status").getAsString().equals("PASS")
                && input == expected && inventory == 0;
    }

    private boolean fresh(String name) throws Exception {
        Path path = work.resolve(name);
        return Files.exists(path) && Files.getLastModifiedTime(path).toMillis() >= startedAt;
    }

    private void write(String name, String content) throws Exception {
        Files.createDirectories(work);
        Files.writeString(work.resolve(name), content + "\n");
    }

    private void write(String name, JsonObject content) throws Exception {
        Files.writeString(work.resolve(name), new GsonBuilder().setPrettyPrinting().create().toJson(content) + "\n");
    }

    private void finish(Minecraft mc, String status, String reason) {
        JsonObject report = new JsonObject();
        report.addProperty("status", status);
        report.addProperty("reason", reason);
        report.addProperty("phase", phase);
        report.addProperty("wire_stack_limits_passed", stackLimitsPassed);
        report.addProperty("normal_quick_move_passed", normalPassed);
        report.addProperty("blast_quick_move_passed", blastPassed);
        report.addProperty("normal_server_state_passed", normalServerPassed);
        report.addProperty("blast_server_state_passed", blastServerPassed);
        report.addProperty("native_blast_cooking_passed", nativeBlastCookPassed);
        try { write("client-result.json", report); }
        catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("[furnace-click-sync-client] " + report);
        mc.stop();
    }
}
