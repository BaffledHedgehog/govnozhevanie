package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only native roof portal regression loaded by check-content-edges.py. */
public final class NetherRoofPortalProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final Map<ServerLevel, Map<BlockPos, net.minecraft.world.level.block.state.BlockState>> oldBlocks = new IdentityHashMap<>();
    private final Map<ServerLevel, Set<Long>> addedForceloads = new IdentityHashMap<>();
    private MinecraftServer server;
    private ServerLevel nether, overworld;
    private BlockPos shaft, roofPortalPos, overPortalPos;
    private NetherPortalLinks.Endpoint roofEndpoint;
    private int netherChunkX, netherChunkZ, overChunkX, overChunkZ, ticks;
    private boolean ownsPairEndpoint, done;
    private ServerPlayer modernPlayer, legacyPlayer, unauthorized;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || s != server) return;
            try { tick(); } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("roof portal probe stopped before completion"));
        });
    }

    private void setup() {
        nether = server.getLevel(Level.NETHER);
        overworld = server.overworld();
        if (nether == null) throw new IllegalStateException("Nether unavailable");
        long seed = System.nanoTime();
        long cellX = 1 + Math.floorMod(seed, 8);
        long cellZ = -1 - Math.floorMod(seed >>> 7, 8);
        shaft = NetherRoofHoles.candidate(nether, cellX, cellZ);
        netherChunkX = shaft.getX() >> 4;
        netherChunkZ = shaft.getZ() >> 4;
        roofPortalPos = chooseRoofPortal(netherChunkX, netherChunkZ, shaft);
        int overX = Math.multiplyExact(roofPortalPos.getX(), 8)
                + (Math.floorMod(roofPortalPos.getX(), 2) == 0 ? 8 : 0);
        int overZ = Math.multiplyExact(roofPortalPos.getZ(), 8)
                + (Math.floorMod(roofPortalPos.getZ(), 2) == 0 ? 8 : 0);
        overPortalPos = new BlockPos(overX, roofPortalPos.getY(), overZ);
        overChunkX = overPortalPos.getX() >> 4;
        overChunkZ = overPortalPos.getZ() >> 4;
        force(nether, netherChunkX, netherChunkZ);
        force(overworld, overChunkX, overChunkZ);
        checks.add("requested one deterministic Nether candidate chunk and its paired Overworld fixture chunk");
    }

    private void tick() {
        if (++ticks > 300) throw new IllegalStateException("portal fixture chunks did not reach FULL within 300 ticks");
        LevelChunk roofChunk = nether.getChunkSource().getChunkNow(netherChunkX, netherChunkZ);
        LevelChunk overChunk = overworld.getChunkSource().getChunkNow(overChunkX, overChunkZ);
        if (roofChunk == null || overChunk == null
                || !NetherRoofHoles.isHole(nether, shaft.getX(), shaft.getZ())) return;
        checks.add("both fixture chunks reached server FULL availability");
        prepareWorld();
        runNativeRoundTrip("RoofModern", false);
        runNativeRoundTrip("RoofLegacy", true);
        runUnauthorizedTeleport();
        finish(null);
    }

    private void prepareWorld() {
        require(NetherRoofHoles.isHole(nether, shaft.getX(), shaft.getZ()), "candidate shaft fixture is traversable");
        BlockPos passage = new BlockPos(shaft.getX(), 125, shaft.getZ());
        set(nether, passage, Blocks.NETHERRACK.defaultBlockState());
        require(!NetherRoofHoles.isHole(nether, shaft.getX(), shaft.getZ()),
                "a filled original bedrock passage remains invalid");
        set(nether, passage, Blocks.AIR.defaultBlockState());
        // Live report: X466/Z-863 was open through the roof, with netherrack at Y183.
        set(nether, new BlockPos(shaft.getX(), 183, shaft.getZ()), Blocks.NETHERRACK.defaultBlockState());
        set(nether, new BlockPos(shaft.getX(), nether.getMaxY()-1, shaft.getZ()), Blocks.STONE.defaultBlockState());
        require(NetherRoofHoles.isHole(nether, shaft.getX(), shaft.getZ()),
                "buildings at Y183 and the build limit above an open roof passage do not revoke access");
        require(frameAreaClear(nether, roofPortalPos), "roof portal fixture does not overlap existing blocks");
        require(frameAreaClear(overworld, overPortalPos), "Overworld portal fixture does not overlap existing blocks");
        frame(nether, roofPortalPos);
        frame(overworld, overPortalPos);
        roofEndpoint = NetherPortalLinks.endpointAt(nether, roofPortalPos);
        var overEndpoint = NetherPortalLinks.endpointAt(overworld, overPortalPos);
        require(roofEndpoint != null && overEndpoint != null, "paired portal frames canonicalize to native endpoints");
        require(roofEndpoint.position().pos().getY() >= 128, "Nether endpoint is above the roof access boundary");
        require(!NetherPortalLinks.hasPair(nether, roofEndpoint), "random fixture roof endpoint has no pre-existing saved route");
        BlockPos nativeSearch = new BlockPos(roofPortalPos.getX() * 8, roofPortalPos.getY(), roofPortalPos.getZ() * 8);
        var nativePoi = overworld.getPortalForcer().findClosestPortalPosition(
                nativeSearch, false, overworld.getWorldBorder());
        require(nativePoi.filter(pos -> inFrame(Vec3.atCenterOf(pos), overPortalPos)).isPresent(),
                "native POI lookup finds the prepared Overworld endpoint without creating another portal");
        ownsPairEndpoint = true;
        checks.add("captured and installed only two portal-frame fixtures; shaft terrain stayed untouched");
    }

    private void runNativeRoundTrip(String name, boolean legacyRoofStart) {
        ServerPlayer player = actor(nether, name);
        if (legacyRoofStart) legacyPlayer = player;
        else modernPlayer = player;
        player.setPos(shaft.getX() + 0.5, 127, shaft.getZ() + 0.5);
        NetherRoofAccess.teleported(player);
        NetherRoofAccess.allow(player);
        player.setPos(shaft.getX() + 0.5, 129, shaft.getZ() + 0.5);
        require(NetherRoofAccess.allow(player), name + " physically crosses the generated shaft");

        if (legacyRoofStart) {
            TagValueOutput oldSave = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
            player.saveWithoutId(oldSave);
            CompoundTag oldData = oldSave.buildResult();
            CompoundTag oldAttachments = oldData.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
            oldAttachments.remove("govnoshevanie2:nether_roof_earned");
            oldData.put(AttachmentTarget.NBT_ATTACHMENT_KEY, oldAttachments);
            player.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), oldData));
            require(oldAttachments.getIntOr("govnoshevanie2:nether_roof_trip", 0) == 1
                            && !oldAttachments.getBooleanOr("govnoshevanie2:nether_roof_earned", false),
                    "legacy roof-start save has trip=1 and no new earned marker");
            player = reload(player, name + "Old", nether, oldData);
            legacyPlayer = player;
            TagValueOutput oldReloaded = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
            player.saveWithoutId(oldReloaded);
            CompoundTag oldReloadedAttachments = oldReloaded.buildResult()
                    .getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
            require(oldReloadedAttachments.getIntOr("govnoshevanie2:nether_roof_trip", 0) == 1
                            && !oldReloadedAttachments.getBooleanOr("govnoshevanie2:nether_roof_earned", false),
                    "reloaded legacy roof player still has only old access data");
        }

        travel(player, nether, roofPortalPos, overworld, overPortalPos,
                name + " leaves the roof through the native portal", !legacyRoofStart);
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        player.saveWithoutId(output);
        CompoundTag saved = output.buildResult();
        CompoundTag attachments = saved.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        require(attachments.getBooleanOr("govnoshevanie2:nether_roof_earned", false),
                name + " persists earned authorization through native outbound callback ordering");
        if (legacyRoofStart) require(attachments.getIntOr("govnoshevanie2:nether_roof_trip", 0) == 0,
                "cooldown-missed legacy departure clears trip only after pre-transition proof was saved");
        else require(attachments.getIntOr("govnoshevanie2:nether_roof_trip", 0) == 2,
                name + " retains outbound portal trip state");
        player = reload(player, name + "OW", overworld, saved);
        if (legacyRoofStart) legacyPlayer = player;
        else modernPlayer = player;
        require(player.level() == overworld, name + " remains in Overworld after player-data reload");
        require(NetherPortalLinks.findReturn(player, overPortalPos, nether, nether.getWorldBorder())
                        .filter(roofEndpoint.position().pos()::equals).isPresent(),
                name + " resolves the exact saved roof endpoint after player-data reload");

        travel(player, overworld, overPortalPos, nether, roofPortalPos,
                name + " returns through the same persisted native portal pair", !legacyRoofStart);
        require(player.getY() >= 128 && NetherRoofAccess.allow(player),
                name + " retains roof access after native return and callback ordering");
        NetherRoofSafety.check(player);
        require(player.level() == nether && player.getY() >= 128,
                name + " is not rescued down after the return safety check");
    }

    private void travel(ServerPlayer player, ServerLevel from, BlockPos source,
            ServerLevel expectedLevel, BlockPos expectedPortal, String check, boolean cooldown) {
        player.setPortalCooldown(cooldown ? 80 : 0);
        player.setPos(Vec3.atBottomCenterOf(source));
        var transition = ((NetherPortalBlock) Blocks.NETHER_PORTAL).getPortalDestination(from, player, source);
        require(transition != null && transition.newLevel() == expectedLevel,
                check + " resolves to " + (transition == null ? "null" : transition.newLevel().dimension().identifier()));
        player.teleport(transition);
        require(player.level() == expectedLevel && inFrame(player.position(), expectedPortal), check + " completes the level transition");
    }

    private void runUnauthorizedTeleport() {
        unauthorized = actor(overworld, "RoofDirect");
        var transition = new TeleportTransition(nether, Vec3.atBottomCenterOf(roofPortalPos), Vec3.ZERO,
                0, 0, TeleportTransition.DO_NOTHING);
        unauthorized.teleport(transition);
        require(unauthorized.level() == nether && unauthorized.getY() >= 128,
                "unearned direct dimension teleport reaches the fixture roof");
        NetherRoofAccess.teleported(unauthorized);
        require(!NetherRoofAccess.allow(unauthorized), "direct roof teleport without the native paired route stays unauthorized");
        Vec3 arrival = unauthorized.position();
        for (int i = 0; i < 64; i++) NetherRoofSafety.check(unauthorized);
        require(unauthorized.position().equals(arrival),
                "unearned roof entry stays in place after 64 safety checks; rescue teleport is disabled");
    }

    private void frame(ServerLevel level, BlockPos origin) {
        for (int dx = -1; dx <= 2; dx++) {
            set(level, origin.offset(dx, -1, 0), Blocks.OBSIDIAN.defaultBlockState());
            set(level, origin.offset(dx, 3, 0), Blocks.OBSIDIAN.defaultBlockState());
        }
        for (int y = 0; y < 3; y++) {
            set(level, origin.offset(-1, y, 0), Blocks.OBSIDIAN.defaultBlockState());
            set(level, origin.offset(2, y, 0), Blocks.OBSIDIAN.defaultBlockState());
        }
        var portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.X);
        for (int dx = 0; dx < 2; dx++) for (int y = 0; y < 3; y++) set(level, origin.offset(dx, y, 0), portal);
    }

    private void set(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        oldBlocks.computeIfAbsent(level, ignored -> new LinkedHashMap<>())
                .putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private boolean frameAreaClear(ServerLevel level, BlockPos origin) {
        for (int dx = -1; dx <= 2; dx++) for (int y = -1; y <= 3; y++)
            if (!level.getBlockState(origin.offset(dx, y, 0)).isAir()) return false;
        return true;
    }

    private void force(ServerLevel level, int x, int z) {
        long key = ChunkPos.pack(x, z);
        if (level.getForceLoadedChunks().contains(key)) return;
        level.setChunkForced(x, z, true);
        addedForceloads.computeIfAbsent(level, ignored -> new LinkedHashSet<>()).add(key);
    }

    private BlockPos chooseRoofPortal(int chunkX, int chunkZ, BlockPos hole) {
        int baseX = chunkX << 4, baseZ = chunkZ << 4;
        for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) {
            BlockPos candidate = new BlockPos(baseX + x, 130, baseZ + z);
            boolean overlapsHole = hole.getZ() == candidate.getZ()
                    && hole.getX() >= candidate.getX() - 1 && hole.getX() <= candidate.getX() + 2;
            if (!overlapsHole) return candidate;
        }
        throw new IllegalStateException("no room for a roof portal fixture beside the shaft");
    }

    private ServerPlayer actor(ServerLevel level, String name) {
        String bounded = name.substring(0, Math.min(16, name.length()));
        return FakePlayer.get(level, new GameProfile(UUID.nameUUIDFromBytes(bounded.getBytes(StandardCharsets.UTF_8)), bounded));
    }

    private ServerPlayer reload(ServerPlayer previous, String name, ServerLevel level, CompoundTag data) {
        ServerPlayer loaded = actor(level, name);
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), data));
        NetherRoofAccess.teleported(previous);
        previous.discard();
        return loaded;
    }

    private boolean inFrame(Vec3 position, BlockPos root) {
        double dx = position.x - (root.getX() + 0.5), dz = position.z - (root.getZ() + 0.5);
        return dx * dx + dz * dz < 9 && position.y >= root.getY() - 1 && position.y <= root.getY() + 4;
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (ownsPairEndpoint && roofEndpoint != null && nether != null)
            NetherPortalLinks.forgetEndpoint(nether, roofEndpoint);
        for (var entry : oldBlocks.entrySet()) for (var block : entry.getValue().entrySet())
            entry.getKey().setBlock(block.getKey(), block.getValue(), 3);
        for (var entry : addedForceloads.entrySet()) for (long key : entry.getValue())
            entry.getKey().setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
        for (ServerPlayer player : new ServerPlayer[]{modernPlayer, legacyPlayer, unauthorized})
            if (player != null) player.discard();
        try {
            var report = new LinkedHashMap<String, Object>();
            report.put("mode", "nether-roof-portal");
            report.put("status", failure == null ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("ticks", ticks);
            if (failure != null) report.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }

    private void require(boolean condition, String check) {
        if (!condition) throw new IllegalStateException(check);
        checks.add(check);
    }
}
