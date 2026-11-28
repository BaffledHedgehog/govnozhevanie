package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Dev-only native portal integration probe. Run only in a disposable test world with -Dgv2.portalReturnProbe=true. */
public final class NetherPortalReturnProbe implements ModInitializer {
    private final Map<ServerLevel, Map<BlockPos, net.minecraft.world.level.block.state.BlockState>> restore = new IdentityHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();

    private static final BlockPos OVERWORLD_A = new BlockPos(4096, 200, 4096);
    private static final BlockPos OVERWORLD_B = new BlockPos(4160, 200, 4096);
    private static final BlockPos OVERWORLD_COMPETITOR = new BlockPos(4112, 80, 4096);
    private static final BlockPos NETHER_SHARED = new BlockPos(512, 70, 512);

    @Override
    public void onInitialize() {
        if (!Boolean.getBoolean("gv2.portalReturnProbe")) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> run(server)));
    }

    private void run(MinecraftServer server) {
        var overworld = server.getLevel(Level.OVERWORLD);
        var nether = server.getLevel(Level.NETHER);
        if (overworld == null || nether == null) throw new IllegalStateException("Overworld/Nether unavailable");
        double oldCenterX = overworld.getWorldBorder().getCenterX();
        double oldCenterZ = overworld.getWorldBorder().getCenterZ();
        double oldSize = overworld.getWorldBorder().getSize();
        try {
            frame(overworld, OVERWORLD_A);
            frame(overworld, OVERWORLD_B);
            frame(overworld, OVERWORLD_COMPETITOR);
            frame(nether, NETHER_SHARED);

            require(NetherPortalLinks.endpointAt(overworld, OVERWORLD_A) != null
                            && NetherPortalLinks.endpointAt(nether, NETHER_SHARED) != null,
                    "X-axis portal frames are complete and canonicalized");
            require(OVERWORLD_A.getY() - NETHER_SHARED.getY() > 128,
                    "test route spans more than 128 vertical blocks");
        } catch (Throwable failure) {
            failure.printStackTrace();
            failures.add(failure.toString());
            finish(overworld, oldCenterX, oldCenterZ, oldSize);
            return;
        }

        int[] settledTicks = {0};
        boolean[] done = {false};
        ServerTickEvents.END_SERVER_TICK.register(activeServer -> {
            if (activeServer != server || done[0] || settledTicks[0]++ < 2) return;
            done[0] = true;
            try {
                BlockPos nativeSearch = new BlockPos(512, OVERWORLD_A.getY(), 512);
                var nativePoi = nether.getPortalForcer().findClosestPortalPosition(
                        nativeSearch, true, nether.getWorldBorder());
                require(nativePoi.filter(pos -> inFrame(Vec3.atCenterOf(pos), NETHER_SHARED)).isPresent(),
                        "native Nether POI search after two end ticks: " + nativePoi.orElse(null));
                runRoutes(server, overworld, nether, oldCenterX, oldCenterZ, oldSize);
            } catch (Throwable failure) {
                failure.printStackTrace();
                failures.add(failure.toString());
            } finally {
                finish(overworld, oldCenterX, oldCenterZ, oldSize);
            }
        });
    }

    private void runRoutes(MinecraftServer server, ServerLevel overworld, ServerLevel nether,
            double oldCenterX, double oldCenterZ, double oldSize) {
        ServerPlayer first = player(overworld, "PortalReturnA");
        travel(overworld, first, OVERWORLD_A, nether, NETHER_SHARED, "first player enters shared Nether portal");
        roundTripNbt(server, first);

        boolean sourceChunkWasUnloaded = overworld.getChunkSource().getChunkNow(
                OVERWORLD_A.getX() >> 4, OVERWORLD_A.getZ() >> 4) == null;
        travel(nether, first, NETHER_SHARED, overworld, OVERWORLD_A,
                "saved first-player route returns to its high Overworld portal");
        if (sourceChunkWasUnloaded) checks.add("linked endpoint validated after its chunk was unloaded");
        else checks.add("unloaded endpoint case unavailable: POI/ticket kept source chunk loaded");

        ServerPlayer second = player(overworld, "PortalReturnB");
        travel(overworld, second, OVERWORLD_B, nether, NETHER_SHARED, "second player shares the Nether portal");
        travel(nether, second, NETHER_SHARED, overworld, OVERWORLD_B,
                "second player returns to its independent Overworld origin");

        // A nearer, lower portal makes vanilla's ordinary choice observably different from the saved route.
        ServerPlayer borderPlayer = player(overworld, "PortalRetBorder");
        travel(overworld, borderPlayer, OVERWORLD_A, nether, NETHER_SHARED, "border case seeds a fresh route");
        overworld.getWorldBorder().setCenter(OVERWORLD_COMPETITOR.getX() + 0.5,
                OVERWORLD_COMPETITOR.getZ() + 0.5);
        overworld.getWorldBorder().setSize(24.0);
        require(NetherPortalLinks.findReturn(borderPlayer, NETHER_SHARED, overworld,
                        overworld.getWorldBorder()).isEmpty(),
                "out-of-border linked portal is rejected so vanilla can select an in-border fallback");
        overworld.getWorldBorder().setSize(oldSize);
        overworld.getWorldBorder().setCenter(oldCenterX, oldCenterZ);

        ServerPlayer brokenPlayer = player(overworld, "PortalRetBroken");
        travel(overworld, brokenPlayer, OVERWORLD_A, nether, NETHER_SHARED, "broken-frame case seeds a fresh route");
        set(overworld, OVERWORLD_A.offset(-1, 1, 0), Blocks.AIR.defaultBlockState());
        require(NetherPortalLinks.findReturn(brokenPlayer, NETHER_SHARED, overworld,
                        overworld.getWorldBorder()).isEmpty(),
                "portal with a missing frame block is rejected so vanilla can select a fallback");
    }

    private void finish(ServerLevel overworld, double oldCenterX, double oldCenterZ, double oldSize) {
        overworld.getWorldBorder().setSize(oldSize);
        overworld.getWorldBorder().setCenter(oldCenterX, oldCenterZ);
        restore.forEach((level, blocks) -> blocks.forEach((position, state) -> level.setBlock(position, state, 3)));
        try {
            Path report = Path.of(".tools", "portal-return-probe", "result.json");
            Files.createDirectories(report.getParent());
            Files.writeString(report, new com.google.gson.GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", failures.isEmpty() ? "PASS" : "FAIL",
                            "checks", checks, "failures", failures)));
        } catch (Exception writeFailure) {
            failures.add("could not write probe result: " + writeFailure);
            writeFailure.printStackTrace();
        }
        System.out.println("GV2_PORTAL_RETURN_PROBE " + (failures.isEmpty() ? "PASS" : "FAIL")
                + " checks=" + checks + " failures=" + failures);
    }

    private ServerPlayer player(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
        return FakePlayer.get(level, profile);
    }

    private void travel(ServerLevel from, ServerPlayer player, BlockPos source, ServerLevel expectedLevel,
            BlockPos expectedPortal, String check) {
        TeleportTransition transition = destination(from, player, source);
        require(transition.newLevel() == expectedLevel && inFrame(transition.position(), expectedPortal), check + " destination: "
                +transition.newLevel().dimension().identifier()+" "+transition.position()+" expected "+expectedPortal);
        player.teleport(transition);
        require(player.level() == expectedLevel && inFrame(player.position(), expectedPortal), check + " executes natively");
    }

    private TeleportTransition destination(ServerLevel from, ServerPlayer player, BlockPos source) {
        player.setPos(Vec3.atBottomCenterOf(source));
        return ((NetherPortalBlock) Blocks.NETHER_PORTAL).getPortalDestination(from, player, source);
    }

    private void roundTripNbt(MinecraftServer server, ServerPlayer player) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        player.saveWithoutId(output);
        player.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), output.buildResult()));
        checks.add("per-player route survives player NBT save/load");
    }

    private void frame(ServerLevel level, BlockPos origin) {
        // AXIS X frame: two portal blocks wide and three high in the X/Y plane.
        for (int dx = -1; dx <= 2; dx++) {
            set(level, origin.offset(dx, -1, 0), Blocks.OBSIDIAN.defaultBlockState());
            set(level, origin.offset(dx, 3, 0), Blocks.OBSIDIAN.defaultBlockState());
        }
        for (int y = 0; y < 3; y++) {
            set(level, origin.offset(-1, y, 0), Blocks.OBSIDIAN.defaultBlockState());
            set(level, origin.offset(2, y, 0), Blocks.OBSIDIAN.defaultBlockState());
        }
        var portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.X);
        for (int dx = 0; dx < 2; dx++) for (int y = 0; y < 3; y++)
            set(level, origin.offset(dx, y, 0), portal, 18);
    }

    private void set(ServerLevel level, BlockPos position, net.minecraft.world.level.block.state.BlockState state) {
        set(level, position, state, 3);
    }

    private void set(ServerLevel level, BlockPos position, net.minecraft.world.level.block.state.BlockState state,
            int flags) {
        restore.computeIfAbsent(level, ignored -> new LinkedHashMap<>())
                .putIfAbsent(position.immutable(), level.getBlockState(position));
        level.setBlock(position, state, flags);
    }

    private boolean inFrame(Vec3 position, BlockPos root) {
        double dx = position.x - (root.getX() + 0.5);
        double dz = position.z - (root.getZ() + 0.5);
        return dx * dx + dz * dz < 9 && position.y >= root.getY() - 1 && position.y <= root.getY() + 4;
    }

    private void require(boolean value, String check) {
        if (!value) throw new AssertionError(check);
        checks.add(check);
    }
}
