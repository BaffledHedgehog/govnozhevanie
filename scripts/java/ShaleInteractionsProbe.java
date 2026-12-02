package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Small artificial Overworld fixture for shale interactions; never searches generated veins. */
public final class ShaleInteractionsProbe implements ModInitializer {
    private static final BlockPos SOURCE = new BlockPos(8, 180, 8);
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> saved = new HashMap<>();
    private final List<BlockPos> candidates = new ArrayList<>();
    private final List<String> checks = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer actor;
    private int startupTicks, phase, waitTicks;
    private boolean wasForced, forced, finished;
    private String failure;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.getLevel(Level.OVERWORLD);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!finished) finish("server stopped early"); });
    }

    private void tick(MinecraftServer tickingServer) {
        if (finished || tickingServer != server || ++startupTicks < 80) return;
        try {
            if (phase == 0) { setup(); phase = 1; return; }
            switch (phase) {
                case 1 -> { // Native delayed mining path (3 ticks).
                    if (waitTicks++ == 0) {
                        level.setBlock(SOURCE, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
                        ((UnreachableShaleBlock) Content.UNREACHABLE_SHALE).beginMining(level, SOURCE);
                    }
                    if (waitTicks >= 5) {
                        require(movedOreExists(), "delayed mining did not teleport shale");
                        checks.add("delayed_mining_teleports=true"); resetFixture(); phase++; waitTicks = 0;
                    }
                }
                case 2 -> { // Both resolver directions exercise native push and sticky pull.
                    checkPiston(true); resetFixture(); checkPiston(false);
                    checks.add("piston_push_and_sticky_pull_teleport=true"); resetFixture(); phase++; waitTicks = 0;
                }
                case 3 -> { // Mechanism cursor zero targets core + (-3,-1,-3).
                    if (waitTicks == 0) {
                        BlockPos core = SOURCE.offset(3, 1, 3);
                        level.setBlock(SOURCE, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
                        require(MechanismMiner.work(level, core, new MechanismMiner.State(), List.of()),
                                "MechanismMiner did not process fixture target");
                        require(level.getBlockTicks().hasScheduledTick(SOURCE, Content.UNREACHABLE_SHALE),
                                "MechanismMiner did not schedule shale mining teleport");
                    }
                    if (++waitTicks >= 5) {
                        require(!level.getBlockState(SOURCE).is(Content.UNREACHABLE_SHALE) && movedOreExists(),
                                "MechanismMiner mining did not teleport shale");
                        checks.add("mechanism_miner_teleports=true"); resetFixture(); phase++; waitTicks = 0;
                    }
                }
                case 4 -> { checkSuspensionImmediateBreak(); phase++; waitTicks = 0; }
                case 5 -> { checkTntImmediateBreak(); phase++; waitTicks = 0; }
                default -> finish(null);
            }
        } catch (Throwable problem) {
            problem.printStackTrace(); finish(problem.toString());
        }
    }

    private void setup() {
        var chunkPos = net.minecraft.world.level.ChunkPos.containing(SOURCE);
        wasForced = level.getForceLoadedChunks().contains(chunkPos.pack());
        if (!wasForced) forced = level.setChunkForced(chunkPos.x(), chunkPos.z(), true);
        level.getChunk(0, 0);
        require(level.getChunkSource().getChunkNow(0, 0) != null, "fixture chunk not loaded");
        remember(SOURCE);
        remember(SOURCE.west());
        // All destinations remain inside chunk (0,0), beyond TNT's blast, and within radius 20.
        for (int dy : new int[]{-10, -8, -6, 6, 8, 10}) for (int dx : new int[]{-7, -6, 6, 7}) {
            BlockPos p = SOURCE.offset(dx, dy, 0);
            if (p.distSqr(SOURCE) > 400) continue;
            candidates.add(p);
            remember(p);
            level.setBlock(p, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        require(candidates.size() >= 20, "fixture lacks enough loaded teleport destinations");
        actor = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2ShaleProbe"));
        actor.updateOptions(new ClientInformation("en_us", 2, net.minecraft.world.entity.player.ChatVisiblity.FULL,
                true, 0, net.minecraft.world.entity.HumanoidArm.RIGHT, false, true,
                net.minecraft.server.level.ParticleStatus.ALL));
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        actor.getAbilities().invulnerable = true;
        actor.setNoGravity(true);
        actor.setPos(SOURCE.getX() + .5, SOURCE.getY() + 2, SOURCE.getZ() - 2);
        level.addNewPlayer(actor);
    }

    private void checkPiston(boolean extending) {
        level.setBlock(SOURCE, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        BlockPos piston = extending ? SOURCE.west() : SOURCE.west(2);
        if (!extending) level.setBlock(SOURCE.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        var resolver = new PistonStructureResolver(level, piston, Direction.EAST, extending);
        require(!resolver.resolve(), (extending ? "push" : "sticky pull") + " was not cancelled");
        require(movedOreExists(), (extending ? "push" : "sticky pull") + " did not teleport shale");
    }

    private void checkSuspensionImmediateBreak() {
        resetFixture();
        level.setBlock(SOURCE, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        actor.getInventory().setSelectedItem(new ItemStack(Content.DRILLING_SUSPENSION));
        var hit = new BlockHitResult(Vec3.atCenterOf(SOURCE), Direction.UP, SOURCE, false);
        Content.DRILLING_SUSPENSION.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit));
        require(!level.getBlockState(SOURCE).is(Content.UNREACHABLE_SHALE), "drilling suspension did not break shale");
        require(!movedOreExists(), "drilling suspension incorrectly triggered delayed teleport");
        require(hasGemDrop(), "drilling suspension native break did not emit gem loot");
        checks.add("suspension_breaks_without_teleport_and_drops_gem=true");
        clearNearbyDrops(); resetFixture();
    }

    private void checkTntImmediateBreak() {
        resetFixture();
        level.setBlock(SOURCE, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        level.explode(null, SOURCE.getX() + .5, SOURCE.getY() + .5, SOURCE.getZ() + .5,
                4.0F, Level.ExplosionInteraction.TNT);
        require(!level.getBlockState(SOURCE).is(Content.UNREACHABLE_SHALE), "TNT did not break shale immediately");
        require(!movedOreExists(), "TNT incorrectly triggered delayed teleport");
        require(hasGemDrop(), "TNT native break did not emit gem loot");
        checks.add("tnt_breaks_without_teleport_and_drops_gem=true");
        clearNearbyDrops(); resetFixture();
    }

    private boolean movedOreExists() {
        for (BlockPos p : candidates) if (level.getBlockState(p).is(Content.UNREACHABLE_SHALE)) return true;
        return false;
    }

    private boolean hasGemDrop() {
        AABB area = new AABB(SOURCE).inflate(24);
        return !level.getEntitiesOfClass(ItemEntity.class, area,
                item -> item.getItem().is(Content.UNREACHABLE_GEM)).isEmpty();
    }

    private void clearNearbyDrops() {
        AABB area = new AABB(SOURCE).inflate(24);
        level.getEntitiesOfClass(ItemEntity.class, area).forEach(Entity::discard);
        level.getEntitiesOfClass(ExperienceOrb.class, area).forEach(Entity::discard);
    }

    private void resetFixture() {
        for (BlockPos p : candidates) if (level.getBlockState(p).is(Content.UNREACHABLE_SHALE))
            level.setBlock(p, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_ALL);
        restore();
        for (BlockPos p : candidates) level.setBlock(p, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.getBlockTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(SOURCE));
    }

    private void remember(BlockPos p) { saved.putIfAbsent(p.immutable(), level.getBlockState(p)); }
    private void restore() { saved.forEach((p, state) -> level.setBlock(p, state, Block.UPDATE_ALL)); }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private void finish(String problem) {
        if (finished) return;
        finished = true;
        failure = problem;
        try {
            clearNearbyDrops();
            restore();
            if (actor != null) level.removePlayerImmediately(actor, Entity.RemovalReason.DISCARDED);
            if (forced && !wasForced) level.setChunkForced(0, 0, false);
        } catch (Throwable cleanup) { cleanup.printStackTrace(); if (failure == null) failure = cleanup.toString(); }
        String result = "{\"status\":\"" + (failure == null ? "PASS" : "FAIL") + "\",\"checks\":[\""
                + String.join("\",\"", checks) + "\"]" + (failure == null ? "" : ",\"error\":\""
                + failure.replace('\\', '/').replace('"', '\'').replace('\n', ' ') + "\"" ) + "}";
        System.out.println("GV2_SHALE_INTERACTIONS_" + (failure == null ? "PASS " : "FAIL ") + result);
        try {
            Files.writeString(Path.of(System.getProperty("gv2.beamWork"), "shale-interactions.json"),
                    result, StandardCharsets.UTF_8);
        } catch (Exception outputFailure) { outputFailure.printStackTrace(); }
        if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
    }
}
