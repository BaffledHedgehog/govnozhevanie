package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.tags.DialogTags;
import java.nio.file.*;
import java.util.*;

/** Actual client chat decoding and the native pause-screen dialog; never opens an external browser. */
public final class CommunityLinksClientProbe implements ClientModInitializer {
    private static final String URL = "https://discord.gg/b-gensokyo";
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private int ticks, age, stage;
    private boolean ready, done, received;
    @Override public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!message.getString().contains("discord.gg/b-gensokyo")) return;
            try {
                int[] clickable = {0};
                message.visit((Style style, String text) -> {
                    if (!text.isEmpty() && style.getClickEvent() instanceof ClickEvent.OpenUrl url && url.uri().toString().equals(URL)) clickable[0]++;
                    return Optional.empty();
                }, Style.EMPTY);
                require(clickable[0] >= 3, "chat prefix, highlighted link and reminder are clickable");
                require(!message.getString().contains("text.govnoshevanie2"), "chat translations render instead of raw translation keys");
                checks.put("rendered_chat", message.getString()); received = true;
            } catch (Throwable error) { finish(Minecraft.getInstance(), "FAIL", error.toString()); }
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    private void tick(Minecraft mc) {
        if (done) return;
        if (++ticks > 2400) { finish(mc, "FAIL", "timeout at " + stage); return; }
        var server = mc.getCurrentServer(); if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.overlay() != null) return;
        try {
            if (!ready) {
                if (++age < 30) return;
                ready = true; mc.player.connection.sendCommand("login gv2-isolated-render");
                Files.writeString(mc.gameDirectory.toPath().getParent().resolve("community-client-ready"), "ready");
            }
            if (!received) return;
            if (stage == 0) {
                var key = ResourceKey.create(Registries.DIALOG, Identifier.fromNamespaceAndPath("govnoshevanie2", "community"));
                var registry = mc.level.registryAccess().lookupOrThrow(Registries.DIALOG);
                require(registry.getOrThrow(DialogTags.PAUSE_SCREEN_ADDITIONS).stream().anyMatch(holder -> holder.is(key)),
                        "server dialog is synchronized in the native pause-screen additions tag");
                var dialog = (MultiActionDialog) registry.getOrThrow(key).value();
                var action = (StaticAction) dialog.actions().getFirst().action().orElseThrow();
                require(action.value() instanceof ClickEvent.OpenUrl url && url.uri().toString().equals(URL),
                        "client dialog action targets the requested Discord invitation");
                mc.gui.setScreen(new PauseScreen(true)); stage = 1; age = 0;
            } else if (stage == 1 && ++age > 10) {
                var screen = mc.gui.screen();
                require(screen instanceof PauseScreen, "native escape menu is open");
                Button invite = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(button -> button.getMessage().getString().equals(net.minecraft.network.chat.Component
                                .translatable("menu.govnoshevanie2.community.join").getString())).findFirst().orElseThrow();
                require(invite.active, "escape menu has an enabled translated community button");
                Screenshot.grab(mc.gameDirectory, "community-pause.png", mc.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                invite.onPress(new KeyEvent(257, 0, 0)); stage = 2; age = 0;
            } else if (stage == 2 && ++age > 10) {
                var screen = mc.gui.screen();
                require(screen != null && !(screen instanceof PauseScreen), "community button opens its native dialog");
                require(buttons(screen).stream()
                                .anyMatch(button -> button.getMessage().getString().equals(net.minecraft.network.chat.Component
                                        .translatable("menu.govnoshevanie2.community.open").getString())),
                        "dialog shows a translated Discord URL button");
                Screenshot.grab(mc.gameDirectory, "community-dialog.png", mc.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                finish(mc, "PASS", "completed without opening an external URL");
            }
        } catch (Throwable error) { finish(mc, "FAIL", error.toString()); }
    }
    private List<Button> buttons(net.minecraft.client.gui.components.events.ContainerEventHandler container) {
        var result = new ArrayList<Button>();
        for (var child : container.children()) {
            if (child instanceof Button button) result.add(button);
            else if (child instanceof net.minecraft.client.gui.components.events.ContainerEventHandler nested) result.addAll(buttons(nested));
        }
        return result;
    }
    private void require(boolean passed, String check) { if (!passed) throw new AssertionError(check); checks.put(check, true); }
    private void finish(Minecraft mc, String status, String detail) {
        if (done) return; done = true; checks.put("status", status); checks.put("phase", stage); checks.put("screen", mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getName()); checks.put("detail", detail);
        try { Files.writeString(mc.gameDirectory.toPath().resolve("community-client.json"), new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
        catch (Exception error) { error.printStackTrace(); }
        mc.stop();
    }
}
