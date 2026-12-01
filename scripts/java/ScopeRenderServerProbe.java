package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/** Temporary guarded scene for an actual game client, not a player-facing test command. */
public final class ScopeRenderServerProbe implements ModInitializer {
    private static final String RUN_ID = runId();
    private static final String TEST_USER = System.getProperty("gv2.scopeTestUser", "GV2RenderTest");
    private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    private final Map<Long, Boolean> forced = new LinkedHashMap<>();
    private ServerLevel level;
    private ServerPlayer player;
    private ServerPlayer targetPlayer;
    private long originalDayTime;
    private int ticks;
    private int scopeTargetWait;
    private boolean ready, done, dayTimeCaptured;
    private boolean scopeTargetsVerified;
    private boolean authenticated;

    private static String runId() {
        String value = System.getProperty("gv2.scopeRunId", "manual-" + java.util.UUID.randomUUID());
        if (!value.matches("[A-Za-z0-9_-]{1,48}")) throw new IllegalArgumentException("Invalid gv2.scopeRunId");
        return value;
    }

    @Override public void onInitialize() {
        System.out.println("GV2_SCOPE_RUN_ID: " + RUN_ID);
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, bound) -> {
            if (sender.getScoreboardName().equals(TEST_USER)
                    && message.signedContent().equals("gv2_scope_auth_" + RUN_ID)) {
                authenticated = true;
                System.out.println("GV2_SCOPE_AUTHENTICATED[" + RUN_ID + "]: " + TEST_USER);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            for (int z = 29; z <= 30; z++) {
                long key = net.minecraft.world.level.ChunkPos.pack(-38, z);
                forced.put(key, level.getForceLoadedChunks().contains(key));
                level.setChunkForced(-38, z, true);
            }
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "player GV2RenderTarget spawn at -601 251 478.5");
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            if (++ticks > 3600) { cleanup(); return; }
            if (ready) {
                verifyScopeTargets();
                return;
            }
            var connected = server.getPlayerList().getPlayerByName(TEST_USER);
            if (connected == null || !connected.isAlive()) return;
            var target = server.getPlayerList().getPlayerByName("GV2RenderTarget");
            if (target == null || target == connected || !target.isAlive()) {
                if (ticks % 100 == 0) System.out.println("GV2_RENDER_SCENE_WAITING_FOR_CARPET_PLAYER: GV2RenderTarget");
                return;
            }
            player = connected;
            targetPlayer = target;
            if (!authenticated) {
                if (ticks % 100 == 0) System.out.println("GV2_RENDER_SCENE_WAITING_FOR_AUTH: " + TEST_USER);
                return;
            }
            if (level.getChunkSource().getChunkNow(-38, 29) == null
                    || level.getChunkSource().getChunkNow(-38, 30) == null) return;
            try {
                var front = new BlockPos(-602, 251, 489);
                var rear = new BlockPos(-600, 251, 492);
                guard(front); guard(rear);
                for (int x = -601; x <= -599; x++) for (int z = 473; z <= 475; z++)
                    guard(new BlockPos(x, 249, z));
                for (int x = -605; x <= -596; x++) for (int z = 487; z <= 489; z++)
                    guard(new BlockPos(x, 250, z));
                for (int y = 250; y <= 253; y++) for (int x = -600; x <= -598; x++)
                    guard(new BlockPos(x, y, 491));
                var overworldClock = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK)
                        .getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
                originalDayTime = level.clockManager().getInstance(overworldClock).totalTicks();
                dayTimeCaptured = true;
                level.clockManager().setTotalTicks(overworldClock, 18000L);
                level.setBlock(front, Content.ORE.defaultBlockState(), 3);
                level.setBlock(rear, Content.ORE.defaultBlockState(), 3);
                for (BlockPos pos : saved.keySet()) if (!pos.equals(front) && !pos.equals(rear))
                    level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                player.setGameMode(GameType.CREATIVE);
                player.setHealth(player.getMaxHealth());
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.teleportTo(level, -600.5, 250, 474.5, java.util.Set.of(), 0, 0, false);
                player.getInventory().setSelectedSlot(0);
                player.getInventory().setItem(0, new ItemStack(Content.REACTING_SPYGLASS));
                player.getInventory().setItem(1, new ItemStack(net.minecraft.world.item.Items.SPYGLASS));
                player.inventoryMenu.broadcastChanges();
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(0));
                target.teleportTo(level, -602.5, 251, 488, java.util.Set.of(), 0, 0, false);
                summon(server, "minecraft:mannequin", -601.5, 251, 488, "{Tags:[gv2_scope_fixture]}");
                summon(server, "gv2:resonant_creeper", -600.5, 251, 488, "{NoAI:1b,PersistenceRequired:1b,Tags:[gv2_scope_fixture]}");
                summon(server, "gv2:crimson_wither_skeleton", -599.5, 251, 488, "{NoAI:1b,PersistenceRequired:1b,Tags:[gv2_scope_fixture]}");
                summon(server, "gv2:phaseleon_zombie", -598.5, 251, 488, "{NoAI:1b,Invisible:1b,PersistenceRequired:1b,Tags:[gv2_scope_fixture]}");
                ready = true;
                System.out.println("GV2_RENDER_SCENE_READY[" + RUN_ID + "]: targets in row at z=488, 13.5 blocks away: player (-602.5,251,488), mannequin (-601.5,251,488), Resonant Creeper (-600.5,251,488), Crimson Wither Skeleton (-599.5,251,488), far Phaseleon Zombie (-598.5,251,488); ores z=489/492, stone wall z=491");
            } catch (Throwable failure) {
                System.err.println("GV2_RENDER_SCENE_FAILURE " + failure);
                cleanup();
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            if (handler.player == player || handler.player == targetPlayer) cleanup();
        }));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }
    private void guard(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.isAir()) throw new IllegalStateException("Render fixture is occupied: " + pos);
        saved.put(pos, state);
    }
    private void summon(net.minecraft.server.MinecraftServer server, String type, double x, double y, double z, String nbt) {
        String command = "summon " + type + " " + x + " " + y + " " + z + " " + nbt;
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }
    private void verifyScopeTargets() {
        if (scopeTargetsVerified || player == null || !player.isUsingItem()) return;
        var fixtureEntities = new java.util.ArrayList<net.minecraft.world.entity.LivingEntity>();
        level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(net.minecraft.world.entity.LivingEntity.class),
                new AABB(-603, 249, 487, -598, 255, 489),
                entity -> entity.entityTags().contains("gv2_scope_fixture"), fixtureEntities, 8);
        boolean mannequin = false, resonant = false, crimson = false, phaseFar = false;
        for (var entity : fixtureEntities) {
            double dx = player.getX() - entity.getX(), dz = player.getZ() - entity.getZ();
            double dy = player.getEyeY() - (entity.getY() + entity.getBbHeight() * .5);
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            boolean phase = PhaseleonZombie.isPhase(entity);
            boolean target = TelescopeVision.isTarget(player, entity);
            mannequin |= entity.getType() == net.minecraft.world.entity.EntityTypes.MANNEQUIN;
            resonant |= entity.getType() == net.minecraft.world.entity.EntityTypes.CREEPER && ResonantCreeper.isResonant(entity);
            crimson |= entity.getType() == net.minecraft.world.entity.EntityTypes.WITHER_SKELETON
                    && CrimsonWitherSkeleton.isCrimson(entity);
            if (phase) {
                // Recipient presentation hides this zombie at sqrt(49) blocks unless
                // TelescopeVision.isTarget(viewer, zombie) activates its scope override.
                phaseFar = distanceSquared >= 49 && target;
            }
        }
        boolean allTargets = TelescopeVision.isTarget(player, targetPlayer);
        for (var entity : fixtureEntities) allTargets &= TelescopeVision.isTarget(player, entity);
        if (mannequin && resonant && crimson && phaseFar && allTargets) {
            scopeTargetsVerified = true;
            logFixtureState();
            System.out.println("GV2_SCOPE_TARGET_PLAYER[" + RUN_ID + "]: pos=" + targetPlayer.position()
                    + " target=" + TelescopeVision.isTarget(player, targetPlayer));
            System.out.println("GV2_SCOPE_TARGETS_PASS[" + RUN_ID + "]: other player, mannequin, Resonant Creeper, Crimson Wither Skeleton, and far-fading Phaseleon Zombie are all private targets");
        } else if (++scopeTargetWait >= 200) {
            scopeTargetsVerified = true;
            logFixtureState();
            System.out.println("GV2_SCOPE_TARGET_PLAYER[" + RUN_ID + "]: pos=" + targetPlayer.position()
                    + " target=" + TelescopeVision.isTarget(player, targetPlayer));
            System.err.println("GV2_SCOPE_TARGETS_FAIL[" + RUN_ID + "]: mannequin=" + mannequin + " resonant=" + resonant
                    + " crimson=" + crimson + " phaseFarPresentation=" + phaseFar + " allTargets=" + allTargets);
        }
    }
    private void logFixtureState() {
        var fixtureEntities = new java.util.ArrayList<net.minecraft.world.entity.LivingEntity>();
        level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(net.minecraft.world.entity.LivingEntity.class),
                new AABB(-620, 235, 470, -580, 270, 510),
                entity -> entity.entityTags().contains("gv2_scope_fixture"), fixtureEntities, 16);
        for (var entity : fixtureEntities) {
            double dx = player.getX() - entity.getX(), dz = player.getZ() - entity.getZ();
            double dy = player.getEyeY() - (entity.getY() + entity.getBbHeight() * .5);
            System.out.println("GV2_SCOPE_FIXTURE_ENTITY[" + RUN_ID + "]: type=" + entity.getType()
                    + " pos=" + entity.position() + " phase=" + PhaseleonZombie.isPhase(entity)
                    + " resonant=" + ResonantCreeper.isResonant(entity)
                    + " crimson=" + CrimsonWitherSkeleton.isCrimson(entity)
                    + " target=" + TelescopeVision.isTarget(player, entity)
                    + " invisible=" + entity.isInvisible() + " invulnerable=" + entity.isInvulnerable()
                    + " distance=" + Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
    }
    private void cleanup() {
        if (done || level == null) return;
        done = true;
        if (player != null) {
            player.releaseUsingItem();
            player.getInventory().clearContent();
            TelescopeVision.stop(player, false);
        }
        if (targetPlayer != null && targetPlayer.isAlive())
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(),
                    "player GV2RenderTarget kill");
        if (level != null) {
            var fixtures = new java.util.ArrayList<net.minecraft.world.entity.LivingEntity>();
            level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(net.minecraft.world.entity.LivingEntity.class),
                    new AABB(-603, 249, 487, -598, 255, 489),
                    entity -> entity.entityTags().contains("gv2_scope_fixture"), fixtures, 16);
            for (var entity : fixtures) entity.discard();
        }
        for (var entry : saved.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (dayTimeCaptured) {
            var overworldClock = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK)
                    .getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
            level.clockManager().setTotalTicks(overworldClock, originalDayTime);
        }
        for (var entry : forced.entrySet()) {
            var pos = net.minecraft.world.level.ChunkPos.unpack(entry.getKey());
            level.setChunkForced(pos.x(), pos.z(), entry.getValue());
        }
        System.out.println("GV2_RENDER_SCENE_CLEANED[" + RUN_ID + "]");
    }
}
