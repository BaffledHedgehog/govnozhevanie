package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Reversible server fixture for phaseleon and crimson client equipment rendering. */
public final class VariantEquipmentRenderFixture implements ModInitializer {
    private static final String[] STAGES = {"phase-near", "phase-far", "phase-return-near", "phase-far-scope",
            "phase-near-invisible", "crimson-bare", "crimson-armored", "crimson-partial-hand-update",
            "crimson-head-removed", "phase-wall-fade", "phase-wall-fade-scope"};
    private static final int X = 8;
    private static final int FLOOR = 199;
    private static final double ACTOR_Z = 15.0;
    private static final double NEAR_Z = ACTOR_Z - Math.sqrt(3.5 * 3.5 - .62 * .62);
    private static final double FAR_Z = ACTOR_Z - Math.sqrt(8.5 * 8.5 - .62 * .62);
    private static final double MID_Z = ACTOR_Z - Math.sqrt(6.0 * 6.0 - .62 * .62);

    private final Path work = Path.of(System.getProperty("gv2.effectWork"));
    private final long started = System.currentTimeMillis();
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private ServerPlayer player;
    private net.minecraft.server.level.ServerLevel level;
    private Zombie phase;
    private WitherSkeleton crimson;
    private Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private GameType oldGameMode;
    private boolean oldFlying, oldTimeSet, done, scopePending, cleaned;
    private long oldTime, stageAt;
    private int stage = -1, age, stageAge;
    private ItemStack oldMainHand;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        System.out.println("[variant-equipment-fixture] waiting for GV2FxRender");
    }

    private void tick(net.minecraft.server.MinecraftServer server) {
        if (done) return;
        try {
            if (++age > 1800) throw new AssertionError("variant equipment fixture timeout");
            if (player == null) {
                level = server.overworld();
                player = server.getPlayerList().getPlayerByName("GV2FxRender");
                if (player == null) return;
                setupPlayer();
                setupPlatform();
                createPhase();
                publish(0);
            }
            Path ready = work.resolve("effect-client-ready");
            if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < started
                    || !player.connection.hasClientLoaded()) return;
            if ((stage == 3 || stage == 10) && scopePending) {
                if (!TelescopeVision.isTarget(player, phase)) return;
                scopePending = false;
            }
            if (stage == 7 && ++stageAge == 2) crimson.setItemSlot(EquipmentSlot.MAINHAND,
                    new ItemStack(Items.NETHERITE_SWORD));
            Path captured = work.resolve("effect-captured-" + stage);
            if (Files.exists(captured) && Files.getLastModifiedTime(captured).toMillis() >= stageAt) advance();
        } catch (Throwable failure) {
            failure.printStackTrace();
            done = true;
            try { Files.writeString(work.resolve("effect-server-error"), failure.toString()); }
            catch (Exception ignored) { }
            cleanup();
        }
    }

    private void setupPlayer() throws Exception {
        Files.createDirectories(work);
        oldPosition = player.position(); oldYaw = player.getYRot(); oldPitch = player.getXRot();
        oldGameMode = player.gameMode.getGameModeForPlayer(); oldFlying = player.getAbilities().flying;
        oldMainHand = player.getMainHandItem().copy();
        ((xyz.nikitacartes.easyauth.interfaces.PlayerAuth) player).easyAuth$setAuthenticated(true);
        oldTime = level.getOverworldClockTime(); oldTimeSet = true;
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "time set 6000");
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.teleportTo(level, X + .5, FLOOR + 1, NEAR_Z, Set.of(), 0, 0, false);
    }

    private void setupPlatform() {
        for (int x = X - 2; x <= X + 2; x++) for (int z = 5; z <= 16; z++) {
            var pos = new BlockPos(x, FLOOR, z);
            if (level.getBlockEntity(pos) != null) throw new IllegalStateException("fixture platform has block entity at " + pos);
            blocks.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        }
    }

    private void createPhase() {
        phase = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        var data = new CompoundTag(); PhaseleonZombie.prepareSummon(data);
        phase.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        phase.setPos(X + .5, FLOOR + 1, ACTOR_Z); facePlayer(phase);
        phase.setNoAi(true); phase.setNoGravity(true);
        equipDiamond(phase);
        phase.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        level.addFreshEntity(phase);
        PhaseleonZombie.prepareTracking(phase);
        require(PhaseleonZombie.isPhase(phase), "phaseleon fixture selection failed");
    }

    private void advance() throws Exception {
        if (stage == 0) { camera(FAR_Z); publish(1); }
        else if (stage == 1) { camera(NEAR_Z); publish(2); }
        else if (stage == 2) {
            camera(FAR_Z);
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Content.REACTING_SPYGLASS));
            Content.REACTING_SPYGLASS.use(level, player, InteractionHand.MAIN_HAND);
            publish(3); scopePending = true;
        } else if (stage == 3) {
            player.stopUsingItem(); TelescopeVision.stop(player, true);
            player.setItemSlot(EquipmentSlot.MAINHAND, oldMainHand.copy());
            camera(NEAR_Z); phase.setInvisible(true); publish(4);
        } else if (stage == 4) {
            phase.discard(); phase = null;
            createCrimson();
            publish(5);
        } else if (stage == 5) {
            equipDiamond(crimson);
            publish(6);
        } else if (stage == 6) {
            crimson.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            stage = 7; stageAge = 0;
            publishCurrent(7);
        } else if (stage == 7) {
            crimson.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            publish(8);
        } else if (stage == 8) {
            crimson.discard(); crimson = null;
            setupOccludingWall(); createPhase(); camera(MID_Z); publish(9);
        } else if (stage == 9) {
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Content.REACTING_SPYGLASS));
            Content.REACTING_SPYGLASS.use(level, player, InteractionHand.MAIN_HAND);
            publish(10); scopePending = true;
        } else {
            player.stopUsingItem(); TelescopeVision.stop(player, true);
            player.setItemSlot(EquipmentSlot.MAINHAND, oldMainHand.copy());
            done = true;
            cleanup();
        }
    }

    private void setupOccludingWall() {
        for (int x = X - 1; x <= X + 1; x++) for (int y = FLOOR + 1; y <= FLOOR + 3; y++) {
            var pos = new BlockPos(x, y, 12);
            if (level.getBlockEntity(pos) != null) throw new IllegalStateException("fixture wall has block entity at " + pos);
            blocks.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        }
    }

    private void createCrimson() {
        crimson = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.COMMAND);
        var data = new CompoundTag(); CrimsonWitherSkeleton.prepareSummon(data);
        crimson.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        crimson.setPos(X + .5, FLOOR + 1, ACTOR_Z); facePlayer(crimson);
        crimson.setNoAi(true); crimson.setNoGravity(true);
        crimson.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        level.addFreshEntity(crimson);
        CrimsonWitherSkeleton.prepareTracking(crimson);
        require(CrimsonWitherSkeleton.isCrimson(crimson), "crimson fixture selection failed");
    }

    private static void equipDiamond(net.minecraft.world.entity.LivingEntity entity) {
        entity.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
        entity.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        entity.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
        entity.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
    }

    private void publish(int next) throws Exception {
        stage = next; stageAge = 0; stageAt = System.currentTimeMillis();
        var expected = new LinkedHashMap<String, String>();
        if (stage <= 4 || stage >= 9) {
            if (stage == 0 || stage == 2 || stage == 3 || stage == 9 || stage == 10) {
                expected.put("head", "minecraft:diamond_helmet");
                expected.put("chest", "minecraft:diamond_chestplate");
                expected.put("legs", "minecraft:diamond_leggings");
                expected.put("feet", "minecraft:diamond_boots");
                expected.put("mainhand", "minecraft:diamond_sword");
            } else expected.putAll(emptyEquipment());
        } else if (stage == 5) {
            expected.put("head", "minecraft:stick|model=govnoshevanie2:crimson_skeleton_head");
            expected.put("chest", "minecraft:stick|asset=govnoshevanie2:crimson_wither_skeleton");
            expected.put("mainhand", "minecraft:netherite_sword"); expected.put("offhand", "empty");
            expected.put("legs", "empty"); expected.put("feet", "empty");
        } else if (stage == 6 || stage == 7) {
            expected.put("head", "minecraft:diamond_helmet");
            expected.put("chest", "minecraft:diamond_chestplate");
            expected.put("legs", "minecraft:diamond_leggings");
            expected.put("feet", "minecraft:diamond_boots");
            expected.put("mainhand", "minecraft:netherite_sword"); expected.put("offhand", "empty");
        } else {
            expected.put("head", "minecraft:stick|model=govnoshevanie2:crimson_skeleton_head");
            expected.put("chest", "minecraft:diamond_chestplate");
            expected.put("legs", "minecraft:diamond_leggings");
            expected.put("feet", "minecraft:diamond_boots");
            expected.put("mainhand", "minecraft:netherite_sword"); expected.put("offhand", "empty");
        }
        var json = new LinkedHashMap<String, Object>();
        json.put("stage", stage); json.put("label", STAGES[stage]);
        json.put("focus_entity_id", stage <= 4 || stage >= 9 ? phase.getId() : crimson.getId());
        json.put("expected", expected);
        Files.writeString(work.resolve("effect-stage.json"), new Gson().toJson(json));
    }

    private void publishCurrent(int next) throws Exception { publish(next); }

    private static Map<String, String> emptyEquipment() {
        return Map.of("head", "empty", "chest", "empty", "legs", "empty", "feet", "empty",
                "mainhand", "empty", "offhand", "empty");
    }

    private void camera(double z) {
        player.teleportTo(level, X + .5, FLOOR + 1, z, Set.of(), 0, 0, false);
    }

    private static void facePlayer(Entity entity) {
        entity.setYRot(180); entity.setYHeadRot(180);
        if (entity instanceof net.minecraft.world.entity.LivingEntity living) living.yBodyRot = 180;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private void cleanup() {
        if (cleaned) return;
        cleaned = true;
        if (player != null) {
            player.stopUsingItem(); TelescopeVision.stop(player, true);
            if (oldMainHand != null) player.setItemSlot(EquipmentSlot.MAINHAND, oldMainHand);
            if (oldPosition != null && level != null)
                player.teleportTo(level, oldPosition.x, oldPosition.y, oldPosition.z, Set.of(), oldYaw, oldPitch, false);
            if (oldGameMode != null) player.setGameMode(oldGameMode);
            player.getAbilities().flying = oldFlying; player.onUpdateAbilities();
        }
        if (phase != null) phase.discard();
        if (crimson != null) crimson.discard();
        if (level != null) {
            blocks.forEach((pos, state) -> level.setBlock(pos, state, 3)); blocks.clear();
            if (oldTimeSet) level.getServer().getCommands().performPrefixedCommand(
                    level.getServer().createCommandSourceStack(), "time set " + oldTime);
        }
    }
}
