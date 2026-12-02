package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Small real-client movement fixture for native spear Lunge III and Grim corrections. */
public final class GrimMovementFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2GrimMove";
    private static final Path WORK = Path.of(System.getProperty("gv2.grimMoveWork", "../.tools/ronin-check/grim-movement"))
            .toAbsolutePath().normalize();
    private static final int X = 80, Z = 80, Y = 180, LENGTH = 32;
    private final Map<BlockPos, BlockState> oldBlocks = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer player;
    private Vec3 oldPosition, oldVelocity;
    private float oldYaw, oldPitch, oldHealth;
    private float oldSaturation;
    private GameType oldGameType;
    private ItemStack oldMainHand = ItemStack.EMPTY;
    private Cow targetCow;
    private boolean oldInvulnerable, oldMayfly, oldFlying, oldNoGravity;
    private int oldFood;
    private boolean authenticated, prepared, measuring, done;
    private final Map<Long, Boolean> oldForced = new LinkedHashMap<>();
    private long runId;
    private int age, measureTicks;
    private double startX, startZ, previousX, previousZ, maxHorizontalSpeed, maxHorizontalStep;
    private int spearUseTicks;
    private boolean sawNativeSpearUse, nativeSpearHit;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.overworld();
            runId = System.currentTimeMillis();
            try {
                Files.createDirectories(WORK);
                for (String file : new String[]{"server-ready.json", "fixture-ready.json", "client-start.json",
                        "client-result.json", "server-result.json", "client-failed"}) Files.deleteIfExists(WORK.resolve(file));
                Files.writeString(WORK.resolve("server-ready.json"), "{\"runId\":" + runId + "}");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            if (handler.player.getGameProfile().name().equals(PLAYER_NAME)) player = handler.player;
        });
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, bound) -> {
            if (sender.getGameProfile().name().equals(PLAYER_NAME)
                    && message.signedContent().equals("gv2_grim_movement_ready")) authenticated = true;
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!done) finish("server stopped early"); });
    }

    private void tick(MinecraftServer ticking) {
        if (done || ticking != server) return;
        try {
            if (++age > 1800) { finish("TIMEOUT"); return; }
            if (Files.exists(WORK.resolve("client-failed"))) { finish("CLIENT_FAILED: " + Files.readString(WORK.resolve("client-failed"))); return; }
            if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (!authenticated || player == null) return;
            if (!prepared) { prepare(); return; }
            if (Files.exists(WORK.resolve("client-start.json")) && !measuring) {
                measuring = true; measureTicks = 0; startX = previousX = player.getX(); startZ = previousZ = player.getZ();
            }
            if (!measuring) return;
            measureTicks++;
            Vec3 velocity = player.getDeltaMovement();
            maxHorizontalSpeed = Math.max(maxHorizontalSpeed, Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z));
            double dxTick = player.getX() - previousX, dzTick = player.getZ() - previousZ;
            maxHorizontalStep = Math.max(maxHorizontalStep, Math.sqrt(dxTick * dxTick + dzTick * dzTick));
            previousX = player.getX(); previousZ = player.getZ();
            if (player.isUsingItem() && player.getUseItem().is(Items.NETHERITE_SPEAR)) {
                sawNativeSpearUse = true;
                spearUseTicks++;
            }
            if (targetCow != null && targetCow.getHealth() < targetCow.getMaxHealth()) nativeSpearHit = true;
            if (Files.exists(WORK.resolve("client-result.json"))) finish("CAPTURED");
        } catch (Throwable failure) { finish("FIXTURE_ERROR: " + failure); }
    }

    private void prepare() throws Exception {
        oldPosition = player.position(); oldVelocity = player.getDeltaMovement();
        oldYaw = player.getYRot(); oldPitch = player.getXRot(); oldHealth = player.getHealth();
        oldGameType = player.gameMode.getGameModeForPlayer();
        oldInvulnerable = player.getAbilities().invulnerable;
        oldMayfly = player.getAbilities().mayfly; oldFlying = player.getAbilities().flying;
        oldNoGravity = player.isNoGravity();
        oldFood = player.getFoodData().getFoodLevel();
        oldSaturation = player.getFoodData().getSaturationLevel();
        oldMainHand = player.getItemInHand(InteractionHand.MAIN_HAND).copy();
        List<ChunkPos> chunks = new ArrayList<>();
        for (int cx = X >> 4; cx <= (X + LENGTH - 1) >> 4; cx++) chunks.add(new ChunkPos(cx, Z >> 4));
        for (ChunkPos chunk : chunks) {
            long packed = chunk.pack();
            oldForced.put(packed, level.getForceLoadedChunks().contains(packed));
            level.setChunkForced(chunk.x(), chunk.z(), true);
            level.getChunk(chunk.x(), chunk.z());
        }
        for (int x = X; x < X + LENGTH; x++) {
            for (int z = Z; z <= Z + 2; z++) rememberSafe(new BlockPos(x, Y - 1, z));
            for (int y = Y; y <= Y + 3; y++) rememberSafe(new BlockPos(x, y, Z + 1));
        }
        for (int x = X; x < X + LENGTH; x++) {
            for (int z = Z; z <= Z + 2; z++) level.setBlock(new BlockPos(x, Y - 1, z), Blocks.STONE.defaultBlockState(), 3);
            for (int y = Y; y <= Y + 3; y++) level.setBlock(new BlockPos(x, y, Z + 1), Blocks.AIR.defaultBlockState(), 3);
        }
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().invulnerable = true;
        player.getAbilities().mayfly = false; player.getAbilities().flying = false; player.onUpdateAbilities();
        player.getFoodData().setFoodLevel(20);
        player.setNoGravity(false);
        player.teleportTo(level, X + 2.5, Y, Z + 1.5, Set.of(), -90.0F, 0.0F, false);
        player.setDeltaMovement(Vec3.ZERO); player.resetFallDistance();
        ItemStack spear = new ItemStack(Items.NETHERITE_SPEAR);
        var lunge = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.LUNGE);
        spear.enchant(lunge, 3);
        if (net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(lunge, spear) != 3)
            throw new IllegalStateException("native Lunge III spear setup failed");
        player.setItemInHand(InteractionHand.MAIN_HAND, spear);
        targetCow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        if (targetCow == null) throw new IllegalStateException("native cow target entity type unavailable");
        targetCow.setPos(X + 5.0, Y, Z + 1.5);
        targetCow.setNoAi(true);
        if (!level.addFreshEntity(targetCow)) throw new IllegalStateException("could not add spear target cow");
        player.inventoryMenu.broadcastFullState();
        prepared = true;
        Files.writeString(WORK.resolve("fixture-ready.json"), "{\"runId\":" + runId + "}");
        System.out.println("[grim-movement-fixture] ready Lunge III at " + player.position());
    }

    private void rememberSafe(BlockPos pos) {
        if (level.getBlockEntity(pos) != null)
            throw new IllegalStateException("fixture footprint contains a block entity at " + pos);
        oldBlocks.putIfAbsent(pos, level.getBlockState(pos));
    }

    private void finish(String reason) {
        if (done) return;
        done = true;
        try {
            double dx = player == null || !measuring ? 0 : player.getX() - startX;
            double dz = player == null || !measuring ? 0 : player.getZ() - startZ;
            if (player != null && player.connection != null && oldPosition != null) {
                player.stopUsingItem();
                player.teleportTo(level, oldPosition.x, oldPosition.y, oldPosition.z, Set.of(), oldYaw, oldPitch, false);
                player.setGameMode(oldGameType);
                player.getAbilities().invulnerable = oldInvulnerable;
                player.getAbilities().mayfly = oldMayfly; player.getAbilities().flying = oldFlying; player.onUpdateAbilities();
                player.setNoGravity(oldNoGravity); player.setHealth(Math.min(oldHealth, player.getMaxHealth()));
                player.getFoodData().setFoodLevel(oldFood);
                player.getFoodData().setSaturation(oldSaturation);
                player.setDeltaMovement(oldVelocity);
                player.setItemInHand(InteractionHand.MAIN_HAND, oldMainHand);
                player.inventoryMenu.broadcastFullState();
            }
            if (targetCow != null) targetCow.discard();
            for (var entry : oldBlocks.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            for (var entry : oldForced.entrySet()) {
                if (entry.getValue()) continue;
                ChunkPos chunk = ChunkPos.unpack(entry.getKey());
                level.setChunkForced(chunk.x(), chunk.z(), false);
            }
            double acceptedDistance = Math.sqrt(dx * dx + dz * dz);
            boolean clientPassed = false;
            int clientCorrections = Integer.MAX_VALUE;
            String clientStatus = "missing";
            try {
                var clientResult = JsonParser.parseString(Files.readString(WORK.resolve("client-result.json"))).getAsJsonObject();
                clientStatus = clientResult.get("status").getAsString();
                clientCorrections = clientResult.get("correctionPackets").getAsInt();
                clientPassed = "PASS".equals(clientStatus) && clientCorrections == 0;
            } catch (Exception ignored) { }
            boolean acceptedMovement = reason.equals("CAPTURED") && clientPassed && acceptedDistance > 2.0
                    && maxHorizontalStep > .8 && sawNativeSpearUse && spearUseTicks >= 10 && nativeSpearHit;
            var report = new LinkedHashMap<String, Object>();
            report.put("status", acceptedMovement ? "PASS" : "FAIL");
            report.put("acceptedMovement", acceptedMovement);
            report.put("reason", reason); report.put("runId", runId);
            report.put("serverAcceptedDeltaX", dx); report.put("serverAcceptedDeltaZ", dz);
            report.put("serverAcceptedHorizontalDistance", acceptedDistance);
            report.put("serverMaxHorizontalSpeed", maxHorizontalSpeed);
            report.put("serverMaxHorizontalStep", maxHorizontalStep);
            report.put("sawNativeSpearUse", sawNativeSpearUse); report.put("nativeSpearUseTicks", spearUseTicks);
            report.put("nativeSpearHitConfirmed", nativeSpearHit);
            report.put("clientStatus", clientStatus); report.put("clientCorrectionPackets", clientCorrections);
            report.put("sampleTicks", measureTicks);
            Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            System.out.println("[grim-movement-fixture] " + reason + " acceptedDistance=" + report.get("serverAcceptedHorizontalDistance")
                    + " maxSpeed=" + maxHorizontalSpeed);
        } catch (Exception e) { System.err.println("[grim-movement-fixture] cleanup failed: " + e); }
    }
}
