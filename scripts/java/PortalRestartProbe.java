package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Agent-only two-process check for saved portal pairs and a cold linked endpoint. */
public final class PortalRestartProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.machineWork", "../.tools/mechanics-next-check"));
    private static final Path PHASE_ONE = WORK.resolve("portal-phase1.json");
    private static final Path REPORT = WORK.resolve("portal-restart.json");
    private static final Path PLAYER_NBT = WORK.resolve("portal-player.dat");
    private static final BlockPos A = new BlockPos(128, 160, 128);
    private static final BlockPos B = new BlockPos(256, 160, 128);
    private static final BlockPos COMPETITOR = new BlockPos(184, 80, 192);
    private static final BlockPos NETHER_SHARED = new BlockPos(23, 70, 24);
    private static final GameProfile PLAYER_B = profile("PortalRestartB");
    private final Map<ServerLevel, Map<BlockPos, net.minecraft.world.level.block.state.BlockState>> restore = new IdentityHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final List<ServerPlayer> spawned = new ArrayList<>();
    private int ticks;
    private boolean done;

    @Override public void onInitialize() {
        if (System.getProperty("gv2.machineWork") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> ServerTickEvents.END_SERVER_TICK.register(active -> {
            if (active != server || done || ++ticks < 40) return;
            done = true;
            try {
                if (Integer.getInteger("gv2.portal.phase", 1) == 1) phaseOne(server);
                else phaseTwo(server);
            } catch (Throwable failure) {
                failure.printStackTrace();
                failures.add(failure.toString());
            } finally {
                writeReport(Integer.getInteger("gv2.portal.phase", 1) == 1 ? PHASE_ONE : REPORT);
                if (Integer.getInteger("gv2.portal.phase", 1) == 2) cleanup();
                spawned.forEach(net.minecraft.world.entity.Entity::discard);
                System.out.println("GV2_PORTAL_RESTART_PROBE " + (failures.isEmpty() ? "PASS" : "FAIL")
                        + " phase=" + Integer.getInteger("gv2.portal.phase", 1)
                        + " checks=" + checks + " failures=" + failures);
            }
        }));
    }

    private void phaseOne(MinecraftServer server) throws Exception {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        ServerLevel nether = server.getLevel(Level.NETHER);
        require(overworld != null && nether != null, "Overworld and Nether loaded");
        frame(overworld, A);
        frame(overworld, B);
        frame(overworld, COMPETITOR);
        frame(nether, NETHER_SHARED);

        ServerPlayer playerA = fake(overworld, profile("PortalRestartA"));
        travel(overworld, playerA, A, nether, NETHER_SHARED, "first Overworld endpoint pairs with shared Nether portal");
        ServerPlayer playerB = fake(overworld, PLAYER_B);
        travel(overworld, playerB, B, nether, NETHER_SHARED, "second Overworld endpoint pairs with shared Nether portal");

        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        playerB.saveWithoutId(output);
        NbtIo.writeCompressed(output.buildResult(), PLAYER_NBT);
        checks.add("player B NBT saved while in Nether after vanilla outbound transition");
        require(inFrame(playerB.position(), NETHER_SHARED), "player B remains at shared Nether portal for restart");
        require(Files.isRegularFile(PLAYER_NBT), "phase one player NBT artifact written");
    }

    private void phaseTwo(MinecraftServer server) throws Exception {
        require(Files.isRegularFile(PHASE_ONE)
                        && Files.readString(PHASE_ONE).contains("\"status\": \"PASS\""),
                "phase one passed and root restarted the server");
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        ServerLevel nether = server.getLevel(Level.NETHER);
        require(overworld != null && nether != null, "Overworld and Nether loaded after restart");
        int aChunkX = A.getX() >> 4, bChunkX = B.getX() >> 4, chunkZ = A.getZ() >> 4;
        require(overworld.getChunkSource().getChunkNow(aChunkX, chunkZ) == null,
                "Overworld endpoint A chunk is cold before any endpoint block reads");
        require(overworld.getChunkSource().getChunkNow(bChunkX, chunkZ) == null,
                "Overworld endpoint B chunk is cold before any endpoint block reads");

        ServerPlayer returningB = fake(nether, PLAYER_B);
        returningB.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(),
                NbtIo.readCompressed(PLAYER_NBT, NbtAccounter.unlimitedHeap())));
        require(returningB.level() == nether && inFrame(returningB.position(), NETHER_SHARED),
                "saved player B restored in the Nether after process restart");
        require(returningB.chunkPosition().x() == (NETHER_SHARED.getX() >> 4), "restored player B is near shared Nether endpoint");
        travel(nether, returningB, NETHER_SHARED, overworld, B,
                "global pair and saved per-player preference return to B after restart");
        require(overworld.getChunkSource().getChunkNow(bChunkX, chunkZ) != null,
                "linked cold endpoint B loaded by native transition validation");

        boolean coldA = overworld.getChunkSource().getChunkNow(aChunkX, chunkZ) == null;
        ServerPlayer fresh = fake(nether, profile("PortalRestartFresh"));
        fresh.setPos(Vec3.atBottomCenterOf(NETHER_SHARED));
        var freshTransition = ((NetherPortalBlock) Blocks.NETHER_PORTAL)
                .getPortalDestination(nether, fresh, NETHER_SHARED);
        require(freshTransition != null && freshTransition.newLevel() == overworld
                        && inFrame(freshTransition.position(), A),
                "new player without route attachment resolves one-to-many global pairs by scaled proximity to A");
        require(overworld.getChunkSource().getChunkNow(aChunkX, chunkZ) != null,
                coldA ? "global-only linked cold endpoint A loaded by native transition validation" : "global-only endpoint A remains valid after nearby player chunk tracking");
    }

    private void travel(ServerLevel from, ServerPlayer player, BlockPos source, ServerLevel expectedLevel,
            BlockPos expectedPortal, String check) {
        player.setPos(Vec3.atBottomCenterOf(source));
        var transition = ((NetherPortalBlock) Blocks.NETHER_PORTAL).getPortalDestination(from, player, source);
        require(transition != null && transition.newLevel() == expectedLevel
                        && inFrame(transition.position(), expectedPortal),
                check + " transition: " + (transition == null ? "null" : transition.newLevel().dimension().identifier()
                        + " " + transition.position()));
        player.teleport(transition);
        require(player.level() == expectedLevel && inFrame(player.position(), expectedPortal), check + " native teleport applied");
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
        restore.computeIfAbsent(level, ignored -> new LinkedHashMap<>())
                .putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void cleanup() {
        restore.forEach((level, blocks) -> blocks.forEach((pos, state) -> level.setBlock(pos, state, 3)));
    }

    private boolean inFrame(Vec3 position, BlockPos root) {
        double dx = position.x - (root.getX() + 0.5), dz = position.z - (root.getZ() + 0.5);
        return dx * dx + dz * dz < 9 && position.y >= root.getY() - 1 && position.y <= root.getY() + 4;
    }

    private void require(boolean value, String check) {
        if (!value) throw new AssertionError(check);
        checks.add(check);
    }

    private void writeReport(Path path) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                    "status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures)));
        } catch (Exception failure) {
            failure.printStackTrace();
            failures.add("could not write " + path + ": " + failure);
        }
    }

    private ServerPlayer fake(ServerLevel level, GameProfile profile) {
        var player = ProbeActors.create(level, profile);
        spawned.add(player);
        return player;
    }

    private static GameProfile profile(String name) {
        return new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
    }
}
