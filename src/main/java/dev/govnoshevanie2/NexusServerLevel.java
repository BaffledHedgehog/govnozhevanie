package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.NexusClockAccess;
import dev.govnoshevanie2.mixin.NexusClockInstanceAccess;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.ClockState;
import net.minecraft.world.clock.ClockTimeMarker;
import net.minecraft.world.clock.PackedClockStates;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.level.CustomSpawner;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.timeline.Timeline;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A generated dimension with its own native clock manager and saved primary data. */
public final class NexusServerLevel extends ServerLevel {
    private final MinecraftServer nexusServer;
    private final PrimaryLevelData nexusData;
    private final NexusProfile nexusProfile;
    private final Holder<WorldClock> nexusClock;
    private final ServerClockManager nexusClockManager;

    public NexusServerLevel(MinecraftServer server,
                            LevelStorageSource.LevelStorageAccess storage,
                            PrimaryLevelData data,
                            NexusProfile profile,
                            LevelStem stem,
                            ClockState savedClock) {
        this(server, storage, data, profile, stem,
                initializeClock(server, profile, stem, Optional.ofNullable(savedClock)));
    }

    private NexusServerLevel(MinecraftServer server,
                             LevelStorageSource.LevelStorageAccess storage,
                             PrimaryLevelData data,
                             NexusProfile profile,
                             LevelStem stem,
                             ClockSetup clockSetup) {
        // These fields are read by virtual overrides that the ServerLevel constructor can call.
        this.nexusServer = server;
        this.nexusData = data;
        this.nexusProfile = profile;
        this.nexusClock = clockSetup.clock();
        this.nexusClockManager = clockSetup.manager();
        super(server, Util.backgroundExecutor(), storage, data, profile.dimension(), stem, false,
                BiomeManager.obfuscateSeed(profile.seed()), List.<CustomSpawner>of(), true);
    }

    @Override
    public ServerClockManager clockManager() {
        return nexusClockManager;
    }

    @Override
    public long getSeed() {
        return nexusProfile.seed();
    }

    public NexusProfile nexusProfile(){return nexusProfile;}

    @Override
    protected void tickTime() {
        super.tickTime();
        nexusClockManager.tick();
        ServerLevel overworld = nexusServer.overworld();
        if (overworld != null) nexusData.setGameTime(overworld.getGameTime());
    }

    /** State for NexusWorlds to persist beside this profile. */
    public ClockState nexusClockState() {
        return nexusClockManager.getInstance(nexusClock).packState();
    }

    private static ClockSetup initializeClock(MinecraftServer server,
                                              NexusProfile profile,
                                              LevelStem stem,
                                              Optional<ClockState> savedClock) {
        Holder<WorldClock> clock = stem.type().value().defaultClock()
                .orElseThrow(() -> new IllegalArgumentException("Nexus dimension type needs a default world clock"));
        ServerClockManager manager = NexusClockAccess.nexus$create(PackedClockStates.EMPTY);
        NexusClockAccess access = (NexusClockAccess) manager;
        access.nexus$setServer(server);
        ServerClockManager.ServerClockInstance instance = new ServerClockManager.ServerClockInstance();
        instance.loadFrom(savedClock.orElseGet(() -> new ClockState(
                profile.initialTime(), 0.0F, profile.timeRate(), profile.pausedTime())));
        Map<ResourceKey<ClockTimeMarker>, ClockTimeMarker> markers =
                ((NexusClockInstanceAccess) (Object) instance).nexus$getTimeMarkers();
        server.registryAccess().lookupOrThrow(Registries.TIMELINE).listElements().forEach(holder -> {
            Timeline timeline = holder.value();
            if (timeline.clock().is(clock)) timeline.registerTimeMarkers(markers::put);
        });
        Map<Holder<WorldClock>, ServerClockManager.ServerClockInstance> clocks = access.nexus$getClocks();
        clocks.put(clock, instance);
        return new ClockSetup(clock, manager);
    }

    private record ClockSetup(Holder<WorldClock> clock, ServerClockManager manager) {}
}
