package dev.govnoshevanie2;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.numbers.FixedFormat;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** TAB health/ping column and TPS header. Updates only when a player's display changes. */
public final class TabStats {
    private static final Identifier HEART_FONT = Identifier.fromNamespaceAndPath("govnoshevanie2", "tab_hearts");
    private static final Style HEART_STYLE = Style.EMPTY.withFont(new net.minecraft.network.chat.FontDescription.Resource(HEART_FONT))
            .withColor(ChatFormatting.WHITE).withBold(false).withItalic(false).withoutShadow();
    private static final String DIGITS = "0123456789.-";
    private static final int[] HEART_ADVANCES = advances("glyphs");
    private static final int[] NUMBER_ADVANCES = advances("numbers");
    private static final int NUMBER_CELL = Arrays.stream(NUMBER_ADVANCES).max().orElseThrow();
    private static final long UPDATE_NANOS = 1_000_000_000L;
    private static final TpsHistory TPS = new TpsHistory();
    private static final Map<ServerGamePacketListenerImpl, Component> HEADERS = new IdentityHashMap<>();
    private static final Map<UUID, DisplayState> SCORES = new HashMap<>();
    private static long lastUpdate;
    private static Component header;
    private static MinecraftServer owner;

    private record DisplayState(int health, int ping) {}

    private TabStats() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(TabStats::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> TabLatency.join(handler));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> refreshName(player));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> refreshName(player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            TabLatency.disconnect(handler);
            HEADERS.remove(handler);
            SCORES.remove(handler.player.getUUID());
            Objective objective = server.getScoreboard().getObjective("gv2_tab_stats");
            if (objective != null) server.getScoreboard().resetSinglePlayerScore(handler.player, objective);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            if (owner == server) { clear(); TabLatency.clear(); }
        });
    }

    public static Component playerName(ServerPlayer player, Component original) {
        var dimension=player.level().dimension();
        ChatFormatting color=dimension.equals(Level.NETHER)?ChatFormatting.GOLD
                :dimension.equals(Level.END)?ChatFormatting.LIGHT_PURPLE
                :NexusProfile.isNexus(dimension)?ChatFormatting.GREEN:ChatFormatting.WHITE;
        return (original==null?Component.literal(player.getGameProfile().name()):original.copy()).withStyle(color);
    }

    private static void refreshName(ServerPlayer player) {
        player.level().getServer().getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME,player));
    }

    private static int[] advances(String key) {
        try (var in = TabStats.class.getResourceAsStream("/govnoshevanie2/tab_heart_metrics.json")) {
            var json = com.google.gson.JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            var rows = json.getAsJsonArray(key);
            int[] result = new int[rows.size()];
            for (int i = 0; i < result.length; i++) result[i] = rows.get(i).getAsJsonObject().get("advance").getAsInt();
            return result;
        } catch (IOException | NullPointerException error) {
            throw new IllegalStateException("Cannot load TAB heart metrics", error);
        }
    }

    private static void tick(MinecraftServer server) {
        long now = System.nanoTime();
        if (owner != server) resetFor(server, now);
        TPS.tick(now);
        if (now - lastUpdate < UPDATE_NANOS) return;
        lastUpdate = now;

        double target = server.tickRateManager().isFrozen() ? 0.0 : server.tickRateManager().tickrate();
        header = Component.translatable("text.govnoshevanie2.tab.tps",
                tpsValue(0, target), tpsValue(1, target), tpsValue(2, target)).withStyle(ChatFormatting.AQUA);

        HEADERS.keySet().removeIf(connection -> connection.player.connection != connection
                || server.getPlayerList().getPlayer(connection.player.getUUID()) != connection.player);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerGamePacketListenerImpl connection = player.connection;
            if (connection == null) continue;
            if (connection.hasClientLoaded() && !header.equals(HEADERS.get(connection))) {
                connection.send(new ClientboundTabListPacket(header, Component.empty()));
                HEADERS.put(connection, header);
            }
            int health = (int) Math.ceil(player.getHealth() + player.getAbsorptionAmount());
            int ping = TabLatency.ping(connection, now);
            DisplayState state = new DisplayState(health, ping);
            UUID id = player.getUUID();
            if (!state.equals(SCORES.get(id))) {
                var scoreboard = server.getScoreboard();
                Objective objective = scoreboard.getObjective("gv2_tab_stats");
                var score = scoreboard.getOrCreatePlayerScore(player, objective);
                score.set(ping < 0 ? 0 : ping);
                score.numberFormatOverride(new FixedFormat(score(health, ping)));
                SCORES.put(id, state);
            }
        }
        SCORES.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static void resetFor(MinecraftServer server, long now) {
        clear();
        owner = server;
        TPS.reset(now);
        lastUpdate = now;
        var board = server.getScoreboard();
        Objective objective = board.getObjective("gv2_tab_stats");
        if (objective == null) objective = board.addObjective("gv2_tab_stats", ObjectiveCriteria.DUMMY,
                Component.empty(), ObjectiveCriteria.RenderType.INTEGER, false, null);
        board.setDisplayObjective(DisplaySlot.LIST, objective);
    }

    private static void clear() {
        HEADERS.clear();
        SCORES.clear();
        TPS.reset(0);
        lastUpdate = 0;
        header = null;
        owner = null;
    }

    private static Component tpsValue(int window, double target) {
        double value = Math.min(target, TPS.average(window));
        ChatFormatting color = target <= 0 ? ChatFormatting.GRAY
                : value >= target * .9 ? ChatFormatting.GREEN
                : value >= target * .75 ? ChatFormatting.YELLOW : ChatFormatting.RED;
        return Component.literal(String.format(Locale.ROOT, "%.1f", value)).withStyle(color);
    }

    private static void glyph(StringBuilder text, int index) { text.append((char) (0xE000 + index)); }
    private static void space(StringBuilder text, int pixels) {
        while (pixels != 0) {
            int step = Math.max(-16, Math.min(16, pixels));
            text.append((char) (0xE200 + step + 16));
            pixels -= step;
        }
    }
    private static Component spacing(int width) {
        var text = new StringBuilder();
        space(text, width);
        return Component.literal(text.toString()).setStyle(HEART_STYLE);
    }
    private static Component number(String value, int color) {
        var text = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            int digit = DIGITS.indexOf(value.charAt(i));
            text.append((char) (0xE100 + digit));
            space(text, NUMBER_CELL - NUMBER_ADVANCES[digit]);
        }
        return Component.literal(text.toString()).setStyle(HEART_STYLE.withColor(color));
    }
    private static String healthNumber(int score) { return Integer.toString((score + 1) / 2); }
    private static int heartWidth(int score) {
        if (score <= 0) return 0;
        int slots = Math.max(score, 20) / 2, step = Math.min(86 / slots, 9);
        return step <= 3 ? healthNumber(score).length() * NUMBER_CELL : (Math.max((score + 1) / 2, slots) - 1) * step + 9;
    }
    private static Component score(int health, int ping) {
        var result = hearts(health).copy().append(spacing(90 - heartWidth(health) + 4));
        String value = ping < 0 ? "-" : Integer.toString(ping);
        int color = ping < 0 ? 0xAAAAAA : ping < 150 ? 0x55FF55 : ping < 300 ? 0xFFFF55 : 0xFF5555;
        return result.append(spacing((5 - value.length()) * NUMBER_CELL)).append(number(value, color));
    }
    private static Component hearts(int score) {
        if (score <= 0) return Component.empty();
        int full = (score + 1) / 2, slots = Math.max(score, 20) / 2, step = Math.min(86 / slots, 9);
        if (step <= 3) return number(healthNumber(score), 0x00FF00);
        var text = new StringBuilder();
        int count = Math.max(full, slots);
        for (int i = 0; i < count; i++) {
            glyph(text, 0);
            int end = HEART_ADVANCES[0];
            if (i < full) {
                space(text, -end);
                int fill = i * 2 + 1 < score ? (i >= 10 ? 3 : 1) : (i >= 10 ? 4 : 2);
                glyph(text, fill);
                end = HEART_ADVANCES[fill];
            }
            space(text, (i == count - 1 ? 9 : step) - end);
        }
        return Component.literal(text.toString()).setStyle(HEART_STYLE);
    }
}
