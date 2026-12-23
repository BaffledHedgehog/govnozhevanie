package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.WeatherAttributes;
import net.minecraft.world.clock.ClockInstance;
import net.minecraft.world.clock.ClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Read-only native sky evaluation; its second clock is exactly 12000 ticks ahead. */
final class PhantomSkyEnvironment {
    static final int BYTES = 83;
    private static final Map<ServerLevel, Views> VIEWS = new IdentityHashMap<>();
    private PhantomSkyEnvironment() {}

    static void clear() { VIEWS.clear(); }
    static void clear(ServerLevel level) { VIEWS.remove(level); }

    static int[] packet(ServerPlayer player) {
        ServerLevel level = skyLevel(player.level());
        Views views = VIEWS.computeIfAbsent(level, Views::new);
        views.refresh();
        Vec3 eye = player.getEyePosition();
        int[] bytes = new int[BYTES];
        boolean local = player.level() == level;
        sample(local ? views.current : views.constantCurrent, eye, bytes, 0);
        sample(local ? views.opposite : views.constantOpposite, eye, bytes, 20);
        sampleClouds(local ? views.current : views.constantCurrent, eye, bytes, 48);
        sampleClouds(local ? views.opposite : views.constantOpposite, eye, bytes, 56);
        fixedPosition(eye.x, bytes, 64);
        fixedPosition(eye.y, bytes, 68);
        fixedPosition(eye.z, bytes, 72);
        long cloudTicks = Math.floorMod(level.getGameTime(), 1L << 48);
        for (int i = 0; i < 6; i++) bytes[76 + i] = (int) (cloudTicks >>> (40 - i * 8)) & 255;
        bytes[40] = unit(1 - level.getRainLevel(1));
        bytes[41] = Math.clamp(Math.min(player.clientInformation().viewDistance(), level.getServer().getPlayerList().getViewDistance()), 2, 255);
        bytes[42] = unit(level.getThunderLevel(1));
        bytes[43] = player.getEyeY() < level.getSeaLevel() ? 1 : 0;
        // Reserved byte: only Nexus opts into local atmosphere/skybox rendering.
        // Vanilla Nether/End retain their previously shipped Overworld sky blocks.
        if (NexusProfile.isNexus(level.dimension())) bytes[44] = 128 | switch(level.dimensionType().skybox()) {
            case OVERWORLD -> 1;
            case END -> 2;
            case NONE -> 3;
        };
        bytes[47] = 179;
        bytes[82] = 194;
        return bytes;
    }

    static ServerLevel skyLevel(ServerLevel viewed) {
        return NexusProfile.isNexus(viewed.dimension()) ? viewed : viewed.getServer().overworld();
    }

    private static void sample(EnvironmentAttributeSystem environment, Vec3 eye, int[] bytes, int start) {
        color(environment.getValue(EnvironmentAttributes.SKY_COLOR, eye), bytes, start);
        color(environment.getValue(EnvironmentAttributes.FOG_COLOR, eye), bytes, start + 3);
        Vector4fc sunrise = environment.getValue(EnvironmentAttributes.SUNRISE_SUNSET_COLOR, eye);
        bytes[start + 6] = unit(sunrise.x()); bytes[start + 7] = unit(sunrise.y());
        bytes[start + 8] = unit(sunrise.z()); bytes[start + 9] = unit(sunrise.w());
        angle(environment.getValue(EnvironmentAttributes.SUN_ANGLE, eye), bytes, start + 10);
        angle(environment.getValue(EnvironmentAttributes.MOON_ANGLE, eye), bytes, start + 12);
        angle(environment.getValue(EnvironmentAttributes.STAR_ANGLE, eye), bytes, start + 14);
        bytes[start + 16] = unit(environment.getValue(EnvironmentAttributes.STAR_BRIGHTNESS, eye));
        int fog = (int) Math.clamp(Math.round(environment.getValue(EnvironmentAttributes.SKY_FOG_END_DISTANCE, eye)), 1, 65535);
        bytes[start + 17] = fog >>> 8; bytes[start + 18] = fog & 255;
        bytes[start + 19] = environment.getValue(EnvironmentAttributes.MOON_PHASE, eye).index();
    }

    private static void sampleClouds(EnvironmentAttributeSystem environment, Vec3 eye, int[] bytes, int start) {
        Vector4fc color = environment.getValue(EnvironmentAttributes.CLOUD_COLOR, eye);
        bytes[start] = unit(color.x()); bytes[start + 1] = unit(color.y());
        bytes[start + 2] = unit(color.z()); bytes[start + 3] = unit(color.w());
        shortFixed(environment.getValue(EnvironmentAttributes.CLOUD_HEIGHT, eye), bytes, start + 4);
        int fog = (int) Math.clamp(Math.round(environment.getValue(EnvironmentAttributes.CLOUD_FOG_END_DISTANCE, eye)), 0, 65535);
        bytes[start + 6] = fog >>> 8; bytes[start + 7] = fog & 255;
    }

    private static void shortFixed(float value, int[] bytes, int start) {
        int encoded = (short) Math.clamp(Math.round(value * 16.0f), Short.MIN_VALUE, Short.MAX_VALUE);
        bytes[start] = encoded >>> 8 & 255;
        bytes[start + 1] = encoded & 255;
    }

    private static void fixedPosition(double value, int[] bytes, int start) {
        int encoded = (int) Math.round(value * 16.0);
        bytes[start] = encoded >>> 24 & 255;
        bytes[start + 1] = encoded >>> 16 & 255;
        bytes[start + 2] = encoded >>> 8 & 255;
        bytes[start + 3] = encoded & 255;
    }

    private static int unit(float value) { return Math.clamp(Math.round(value * 255), 0, 255); }
    private static void color(Vector3fc color, int[] bytes, int start) {
        bytes[start] = unit(color.x()); bytes[start + 1] = unit(color.y()); bytes[start + 2] = unit(color.z());
    }
    private static void angle(float degrees, int[] bytes, int start) {
        int encoded = (int) Math.round((degrees / 360.0 - Math.floor(degrees / 360.0)) * 65536) & 65535;
        bytes[start] = encoded >>> 8; bytes[start + 1] = encoded & 255;
    }

    private static final class Views {
        final ServerLevel level;
        final EnvironmentAttributeSystem current, opposite, constantCurrent, constantOpposite;
        long tick = Long.MIN_VALUE, clock = Long.MIN_VALUE;
        Views(ServerLevel level) {
            this.level = level;
            current = build(0, true); opposite = build(12000, true);
            constantCurrent = build(0, false); constantOpposite = build(12000, false);
        }
        EnvironmentAttributeSystem build(int extra, boolean biomes) {
            Holder<WorldClock> defaultClock = level.dimensionType().defaultClock().orElse(null);
            Map<Holder<WorldClock>, ClockInstance> clocks = new HashMap<>();
            ClockManager shifted = holder -> clocks.computeIfAbsent(holder, key -> {
                ClockInstance original = level.clockManager().getInstance(key);
                boolean selected = defaultClock != null && defaultClock.unwrapKey().map(key::is).orElse(key == defaultClock);
                return new ClockInstance() {
                    @Override public long totalTicks() {
                        if (!selected) return original.totalTicks();
                        long now = original.totalTicks();
                        return now + extra + (PhantomMining.solarNight(level) ? 18000 - Math.floorMod(now, 24000) : 0);
                    }
                    @Override public float partialTick() { return original.partialTick(); }
                    @Override public float rate() { return original.rate(); }
                    @Override public boolean isPaused() { return original.isPaused(); }
                };
            });
            var builder = EnvironmentAttributeSystem.builder();
            if (biomes) builder.addStaticLayers(level);
            else {
                builder.addConstantLayer(level.dimensionType().attributes());
                builder.addConstantLayer(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
                        .getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS).value().getAttributes());
            }
            level.dimensionType().timelines().forEach(timeline -> builder.addTimelineLayer(timeline, shifted));
            if (level.canHaveWeather()) WeatherAttributes.addBuiltinLayers(builder, WeatherAttributes.WeatherAccess.from(level));
            return builder.build();
        }
        void refresh() {
            long now = level.getGameTime(), time = level.getDefaultClockTime();
            if (now == tick && time == clock) return;
            tick = now; clock = time;
            current.invalidateTickCache(); opposite.invalidateTickCache();
            constantCurrent.invalidateTickCache(); constantOpposite.invalidateTickCache();
        }
    }
}
