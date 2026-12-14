package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.TextDisplayElement;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Display;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Arrays;

/** Sends the current per-player celestial/mining state through world-pass glyph pixels. */
public final class PhantomSkyPresentation {
    private static final Map<ServerPlayer, State> PLAYERS = new IdentityHashMap<>();
    private static final int[] CONTROL_MARKERS = {0xE7, 0xF0, 0xF4};
    private static final int[] CAMERA_MARKERS = {0xEC, 0xF1, 0xF5};
    private static final int[] CAMERA_HEADERS = {0xED, 0xF2, 0xF6};
    private static final int[] ENVIRONMENT_MARKERS = {0xEE, 0xF3, 0xF7};
    private static final int[] SLOTS = {0, 1, 2, 3, 4, 5, 6};

    private PhantomSkyPresentation() {}

    public static void initialize() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            State state = PLAYERS.remove(handler.player);
            if (state != null) state.close();
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PLAYERS.values().forEach(State::close);
            PLAYERS.clear();
            PhantomSkyEnvironment.clear();
        });
    }

    public static void update(ServerPlayer player, boolean sunHidden, boolean moonHidden,
                              int minedKind, int stage) {
        if (!(player.level() instanceof ServerLevel level) || player.isRemoved()) {
            clear(player);
            return;
        }

        State state = PLAYERS.get(player);
        if (state == null || state.level != level) {
            if (state != null) state.close();
            state = new State(player, level);
            PLAYERS.put(player, state);
        }
        state.update(sunHidden, moonHidden, minedKind, stage);
    }

    public static void clear(ServerPlayer player) {
        State state = PLAYERS.remove(player);
        if (state != null) state.close();
    }

    private static final class State {
        private final ServerLevel level;
        private final ServerPlayer viewer;
        private final ElementHolder holder = new ElementHolder();
        private final TextDisplayElement controlGlyphs = new TextDisplayElement();
        private final TextDisplayElement bodyGlyphs = new TextDisplayElement();
        private final TextDisplayElement cameraGlyphs = new TextDisplayElement();
        private final TextDisplayElement environmentGlyphs = new TextDisplayElement();
        private int[] skyEnvironment;
        private int sunHidden = -1;
        private int moonHidden = -1;
        private int minedKind = -1;
        private int stage = -1;
        private int dayTime = -1;
        private int moonPhase = -1;
        private int sunAngle = -1;
        private int moonAngle = -1;
        private boolean sunBodyMarker;
        private boolean moonBodyMarker;

        private State(ServerPlayer player, ServerLevel level) {
            this.level = level;
            this.viewer = player;
            configure(controlGlyphs, true);
            configure(bodyGlyphs, false);
            configure(cameraGlyphs, true);
            configure(environmentGlyphs, true);
            holder.addElement(controlGlyphs);
            holder.addElement(bodyGlyphs);
            holder.addElement(cameraGlyphs);
            holder.addElement(environmentGlyphs);
            MutableComponent camera = Component.empty();
            for (int copy = 0; copy < 3; copy++) {
                for (int i = 0; i < 8; i++) camera.append(glyph((CAMERA_MARKERS[copy] << 16) | (i << 8)));
                camera.append(glyph(CAMERA_HEADERS[copy] << 16));
            }
            cameraGlyphs.setText(camera);
            new ManualAttachment(holder, level, player::getEyePosition);
            // ManualAttachment has no automatic chunk watcher registration. Keep this
            // control entity private to the player whose shader will consume it.
            holder.startWatching(player);
        }

        private void update(boolean newSunHidden, boolean newMoonHidden, int newMinedKind, int newStage) {
            if (!viewer.connection.hasClientLoaded()) {
                holder.stopWatching(viewer);
                return;
            }
            // Polymer detaches observers during the initial world load and
            // client-world resets. Reattach once that world is ready.
            holder.startWatching(viewer);
            int[] environment = PhantomSkyEnvironment.packet(viewer);
            if (!Arrays.equals(skyEnvironment, environment)) {
                skyEnvironment = environment;
                MutableComponent line = Component.empty();
                for (int copy = 0; copy < 3; copy++)
                    for (int i = 0; i < environment.length; i++)
                        line.append(glyph((ENVIRONMENT_MARKERS[copy] << 16) | (i << 8) | environment[i]));
                environmentGlyphs.setText(line);
            }
            int kind = Math.max(0, Math.min(6, newMinedKind));
            int destroyStage = Math.max(0, Math.min(9, newStage));
            var eye = playerEye();
            // The shader's current/opposite sky samples always come from the
            // Overworld clock. Keep their selector aligned when a sky block is
            // viewed in a dimension whose own clock does not advance.
            ServerLevel skyClockLevel = level.dimension() == net.minecraft.world.level.Level.OVERWORLD
                    ? level : level.getServer().overworld();
            boolean solarNight=PhantomMining.solarNight(skyClockLevel);
            int encodedDayTime = (int) ((solarNight?18_000L:Math.floorMod(skyClockLevel.getDefaultClockTime(),24_000L)) * 4_096L / 24_000L) << 4;
            int encodedMoonPhase = level.environmentAttributes().getValue(EnvironmentAttributes.MOON_PHASE, eye).index()
                    | (level.dimension() == net.minecraft.world.level.Level.OVERWORLD ? 0 : 8);
            boolean showSun = newSunHidden || kind == 1;
            boolean showMoon = newMoonHidden || kind == 2;
            int encodedSunAngle = showSun
                    ? encodeAngle(solarNight?180:level.environmentAttributes().getValue(EnvironmentAttributes.SUN_ANGLE, eye)) : -1;
            int encodedMoonAngle = showMoon
                    ? encodeAngle(solarNight?0:level.environmentAttributes().getValue(EnvironmentAttributes.MOON_ANGLE, eye)) : -1;
            if (sunHidden != (newSunHidden ? 1 : 0) || moonHidden != (newMoonHidden ? 1 : 0)
                    || minedKind != kind || stage != destroyStage || dayTime != encodedDayTime || moonPhase != encodedMoonPhase) {
                sunHidden = newSunHidden ? 1 : 0;
                moonHidden = newMoonHidden ? 1 : 0;
                minedKind = kind;
                stage = destroyStage;
                dayTime = encodedDayTime;
                moonPhase = encodedMoonPhase;
                controlGlyphs.setText(controlLine(sunHidden, moonHidden, minedKind, stage, dayTime, moonPhase));
            }
            if (sunBodyMarker != showSun || moonBodyMarker != showMoon || sunAngle != encodedSunAngle || moonAngle != encodedMoonAngle) {
                sunBodyMarker = showSun;
                moonBodyMarker = showMoon;
                sunAngle = encodedSunAngle;
                moonAngle = encodedMoonAngle;
                bodyGlyphs.setText(bodyLine(sunBodyMarker, moonBodyMarker, sunAngle, moonAngle));
            }
            holder.tick();
        }

        private net.minecraft.world.phys.Vec3 playerEye() {
            return holder.getAttachment().getPos();
        }

        private void close() {
            holder.destroy();
            if (holder.getAttachment() != null) holder.getAttachment().destroy();
        }
    }

    private static int encodeAngle(float degrees) {
        double turns = degrees / 360.0;
        turns -= Math.floor(turns);
        return ((int) Math.floor(turns * 4_096.0 + 0.5) & 0x0FFF) << 4;
    }

    private static void configure(TextDisplayElement element, boolean seeThrough) {
        element.setTextOpacity((byte) 0xFF);
        element.setBackground(0);
        element.setDefaultBackground(false);
        element.setShadow(false);
        element.setSeeThrough(seeThrough);
        element.setTextAlignment(Display.TextDisplay.Align.LEFT);
        element.setDisplaySize(0, 0);
        element.setViewRange(128);
        element.setBillboardMode(Display.BillboardConstraints.FIXED);
    }

    private static Component controlLine(int sunHidden, int moonHidden, int minedKind, int stage,
                                         int dayTime, int moonPhase) {
        int[] values = {sunHidden, moonHidden, minedKind, stage, (dayTime >>> 8) & 0xFF,
                dayTime & 0xFF, moonPhase & 0xFF};
        MutableComponent text = Component.empty();
        for (int copy = 0; copy < 3; copy++)
            for (int i = 0; i < values.length; i++)
                text = text.append(controlGlyph(SLOTS[i], values[i], copy));
        return text;
    }

    private static Component bodyLine(boolean sun, boolean moon, int sunAngle, int moonAngle) {
        MutableComponent text = Component.empty();
        if (sun) text.append(angleGlyph(0xE8, sunAngle));
        if (moon) text.append(angleGlyph(0xE9, moonAngle));
        return text;
    }

    private static Component controlGlyph(int slot, int value, int copy) {
        int rgb = (CONTROL_MARKERS[copy] << 16) | (slot << 8) | (value & 0xFF);
        return glyph(rgb);
    }

    private static Component glyph(int rgb) {
        Style style = Style.EMPTY.withFont(new FontDescription.Resource(Govnoshevanie2.id("phantom_control")))
                .withColor(TextColor.fromRgb(rgb));
        return Component.literal("\uE200").withStyle(style);
    }

    private static Component angleGlyph(int marker, int value) {
        return glyph((marker << 16) | (((value >>> 8) & 0xFF) << 8) | (value & 0xFF));
    }
}
