package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.mixin.MobTargetGoalsAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Console-only native AI, damage, telegraph and friendly-immunity regression. */
public final class MobRetaliationProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> entities = new ArrayList<>();
    private final List<net.minecraft.world.level.ChunkPos> forced = new ArrayList<>();
    private ServerLevel level;
    private BlockState support;
    private final BlockPos floor = new BlockPos(0, 259, 0);
    private boolean done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                if (level.setChunkForced(x, z, true)) forced.add(new net.minecraft.world.level.ChunkPos(x, z));
                level.getChunk(x, z);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++ticks < 40) return;
            done = true;
            String error = null;
            try { run(server); }
            catch (Throwable failure) { error = failure.toString(); failure.printStackTrace(); }
            finally {
                entities.forEach(Entity::discard);
                if (support != null) level.setBlock(floor, support, 3);
                for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
                try {
                    var report = new LinkedHashMap<String, Object>();
                    report.put("status", error == null ? "PASS" : "FAIL");
                    report.put("checks", checks);
                    report.put("error", error);
                    Path path = Path.of(System.getProperty("gv2.retaliationResult"));
                    Files.createDirectories(path.getParent());
                    Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
                } catch (Exception outputError) { outputError.printStackTrace(); }
                server.halt(false);
            }
        });
    }

    private void run(MinecraftServer server) {
        support = level.getBlockState(floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        var attacker = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        add(attacker, .5, 260, .5);
        attacker.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        attacker.setHealth(100);
        attacker.setNoAi(true);

        WitherSkeleton skeleton = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.COMMAND);
        var tag = new CompoundTag(); CrimsonWitherSkeleton.prepareSummon(tag);
        skeleton.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        CrimsonWitherSkeleton.prepareTracking(skeleton);
        add(skeleton, 5.5, 260, .5);
        retaliate(skeleton, attacker);
        require(skeleton.getTarget() == attacker, "native skeleton revenge selects the attacking zombie");
        try (var state = new CrimsonWitherSkeleton.State(skeleton)) {
            state.tick();
            var circles = WorldAttacks.active(level).stream()
                    .filter(effect -> effect instanceof CrimsonCircle circle && circle.owner() == skeleton)
                    .map(effect -> (CrimsonCircle) effect).toList();
            require(state.target == attacker && !circles.isEmpty(), "crimson skeleton creates its pattern for a non-player target");
            float health = attacker.getHealth();
            for (int i = 0; i < CrimsonCircle.CHARGE_TICKS; i++) {
                state.tick();
                for (var circle : circles) circle.tick();
            }
            require(attacker.getHealth() < health, "the telegraphed crimson pattern damages the attacking mob");
        }

        var piglin = EntityTypes.ZOMBIFIED_PIGLIN.create(level, EntitySpawnReason.COMMAND);
        add(piglin, 8.5, 260, 8.5);
        piglin.setNoAi(true);
        var bystander = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        add(bystander, 8.8, 260, 8.5); bystander.setNoAi(true);
        float pigHealth = piglin.getHealth(), mobHealth = bystander.getHealth();
        Vec3 pigMotion = piglin.getDeltaMovement();
        try (var circle = new CrimsonCircle(skeleton, new Vec3(8.5, 260, 8.5), 2)) {
            for (int i = 0; i < CrimsonCircle.CHARGE_TICKS; i++) circle.tick();
        }
        require(piglin.getHealth() == pigHealth && piglin.getDeltaMovement().equals(pigMotion)
                        && bystander.getHealth() < mobHealth,
                "boss circle skips zombified piglin damage and knockback while hitting other mobs");
        require(!skeleton.doHurtTarget(level, piglin) && piglin.getHealth() == pigHealth,
                "crimson skeleton melee also leaves zombified piglins unharmed");

        var player = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2Retaliation"));
        player.setGameMode(GameType.SURVIVAL);
        try (var circle = new CrimsonCircle(player, new Vec3(8.5, 260, 8.5), 2,
                level.damageSources().playerAttack(player), 7, false, 0)) {
            for (int i = 0; i < CrimsonCircle.CHARGE_TICKS; i++) circle.tick();
        }
        require(piglin.getHealth() < pigHealth, "player wand circles retain damage against zombified piglins");

        Creeper creeper = EntityTypes.CREEPER.create(level, EntitySpawnReason.COMMAND);
        tag = new CompoundTag(); ResonantCreeper.prepareSummon(tag);
        creeper.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        ResonantCreeper.prepareTracking(creeper);
        add(creeper, 13.5, 260, .5);
        for (int i = 0; i < 3; i++) ResonantCreeper.prepareTracking(creeper);
        var goals = ((MobTargetGoalsAccess) creeper).gv2$targetGoals();
        var revenge = goals.getAvailableGoals().stream().filter(goal -> goal.getGoal() instanceof HurtByTargetGoal).toList();
        require(revenge.size() == 1 && revenge.getFirst().getPriority() == 0,
                "variant setup/reload keeps one native revenge goal above player acquisition");
        creeper.setTarget(player);
        retaliate(creeper, attacker);
        require(creeper.getTarget() == attacker, "native creeper revenge switches from player to attacking mob");
        try (var state = new ResonantCreeper.State(creeper)) {
            float health = attacker.getHealth();
            state.tick();
            var attack = WorldAttacks.active(level).stream()
                    .filter(effect -> effect instanceof ResonantCreeper.SphereAttack sphere && sphere.owner == creeper)
                    .map(effect -> (ResonantCreeper.SphereAttack) effect).findFirst().orElse(null);
            require(state.victim == attacker && attack != null, "resonant creeper telegraphs against a non-player target");
            if (attack != null) ResonantCreeper.blast(level, attack.sphere.center(), creeper);
            require(attacker.getHealth() < health, "resonant creeper's telegraphed blast damages its mob attacker");
        }
        creeper.setTarget(player);
        player.setGameMode(GameType.CREATIVE);
        require(MobVariant.attackTarget(creeper) == null, "creative players remain excluded");
        player.setGameMode(GameType.SPECTATOR);
        require(MobVariant.attackTarget(creeper) == null, "spectator players remain excluded");
        player.setGameMode(GameType.SURVIVAL);
        require(MobVariant.attackTarget(creeper) == player, "survival players remain valid targets");
        creeper.setNoAi(true);
        require(MobVariant.attackTarget(creeper) == null, "NoAI disables special attacks");
        player.getInventory().clearContent();
        player.discard();
    }

    private void retaliate(Mob mob, LivingEntity attacker) {
        mob.tickCount = 20;
        require(mob.hurtServer(level, level.damageSources().mobAttack(attacker), 1), "native mob hit accepted");
        ((MobTargetGoalsAccess) mob).gv2$targetGoals().tick();
    }

    private <T extends Mob> void add(T entity, double x, double y, double z) {
        entities.add(entity);
        entity.setPos(x, y, z);
        entity.setNoGravity(true);
        require(level.addFreshEntity(entity), "native fixture entity added: " + entity.getType());
    }

    private void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks.add(message);
    }
}
