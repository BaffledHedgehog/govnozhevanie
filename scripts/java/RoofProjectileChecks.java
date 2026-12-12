package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Small native-arrow fixture for roof projectile redirection. */
final class RoofProjectileChecks {
    private RoofProjectileChecks() {}

    static void run(ServerLevel level, ServerPlayer shooter, Enderman inverman, List<String> checks) {
        Map<BlockPos, BlockState> oldBlocks = new LinkedHashMap<>();
        List<Arrow> arrows = new ArrayList<>(3);
        Enderman ordinary = null;
        Vec3 oldShooterPos = shooter.position();
        float oldShooterHealth = shooter.getHealth();
        Vec3 oldMobPos = inverman.position();
        float oldMobHealth = inverman.getHealth();
        boolean oldMobNoAi = inverman.isNoAi();
        double x = oldMobPos.x, y = Math.max(128.0, oldMobPos.y), z = oldMobPos.z;
        try {
            Inverman.markNatural(inverman);
            Inverman.prepareTracking(inverman);
            inverman.setNoAi(true);
            inverman.setPos(x, y, z);
            shooter.setPos(x - 12.0, 128.0, z);
            shooter.setHealth(shooter.getMaxHealth());
            shooter.setInvulnerableTime(0);shooter.damageCooldownTime=0;

            double invermanHealth = inverman.getHealth();
            double before = shooter.getHealth();
            Arrow redirected = fireArrow(level, shooter, new Vec3(x, y + 1.45, z));
            arrows.add(redirected);
            tickUntilDone(redirected, 16);
            require(checks, shooter.getHealth() < before,
                    "native arrow redirects to solo shooter and applies its normal player damage");
            require(checks, Math.abs(inverman.getHealth() - invermanHealth) < 1.0E-6,
                    "redirected native arrow does not damage the Inverman");
            redirected.discard();

            ordinary = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND);
            ordinary.setPos(x + 32.0, y, z);
            ordinary.setNoAi(true);
            level.addFreshEntity(ordinary);
            Inverman.prepareTracking(ordinary);
            double ordinaryX = ordinary.getX();
            shooter.setPos(x + 20.0, 128.0, z);
            double shooterX = shooter.getX();
            Arrow ordinaryArrow = fireArrow(level, shooter, new Vec3(x + 32.0, y + 1.45, z));
            arrows.add(ordinaryArrow);
            tickUntilDone(ordinaryArrow, 16);
            require(checks, !Inverman.isInverman(ordinary) && Math.abs(shooter.getX() - shooterX) < 1.0E-6,
                    "ordinary Enderman does not redirect an incoming arrow to the shooter");
            ordinaryArrow.discard();

            shooter.setPos(x - 12.0, 128.0, z);
            BlockPos wall = BlockPos.containing(x - 5.5, y + 1.0, z);
            setAndRemember(level, oldBlocks, wall, Blocks.OBSIDIAN.defaultBlockState());
            before = shooter.getX();
            Arrow blocked = fireArrow(level, shooter, new Vec3(x, y + 1.45, z));
            arrows.add(blocked);
            tickUntilDone(blocked, 16);
            require(checks, Math.abs(shooter.getX() - before) < 1.0E-6,
                    "solid block before the Inverman prevents projectile redirection");
            blocked.discard();

            shooter.setPos(x - 12.0, 128.0, z);
            require(checks, Inverman.isEligiblePlayer(shooter), "roof-level player is projectile eligible");
            shooter.setPos(1488.5, 127.99, 1500.5);
            require(checks, !Inverman.isEligiblePlayer(shooter), "player below the roof is ineligible");
        } finally {
            for (var entry : oldBlocks.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            arrows.forEach(Arrow::discard);
            if (ordinary != null) ordinary.discard();
            inverman.setPos(oldMobPos);
            inverman.setHealth(Math.min(oldMobHealth, inverman.getMaxHealth()));
            inverman.setNoAi(oldMobNoAi);
            shooter.setPos(oldShooterPos);
            shooter.setHealth(Math.min(oldShooterHealth, shooter.getMaxHealth()));
        }
    }

    private static Arrow fireArrow(ServerLevel level, ServerPlayer shooter, Vec3 target) {
        Arrow arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
        if (arrow == null) throw new AssertionError("could not create native arrow");
        arrow.setOwner(shooter);
        arrow.setPos(shooter.getX(), shooter.getEyeY() - 0.1, shooter.getZ());
        Vec3 direction = target.subtract(arrow.position());
        arrow.shoot(direction.x, direction.y, direction.z, 3.0F, 0.0F);
        if (!level.addFreshEntity(arrow)) throw new AssertionError("could not add native arrow");
        return arrow;
    }

    private static void tickUntilDone(Arrow arrow, int maxTicks) {
        for (int i = 0; i < maxTicks && arrow.isAlive(); i++) arrow.tick();
    }

    private static void setAndRemember(ServerLevel level, Map<BlockPos, BlockState> oldBlocks,
                                       BlockPos pos, BlockState state) {
        oldBlocks.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private static void require(List<String> checks, boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
        checks.add(detail);
    }
}
