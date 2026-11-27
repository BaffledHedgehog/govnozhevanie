package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Runtime-only checks called by MachineProbe while its fixture chunks are already loaded. */
public final class BallChecks {
    private static final String CLOCK_KEY = "govnoshevanie2_last_processed_game_time";
    private static final long MACHINE_AGE = 12_000;
    private static final BlockPos BREWING_POS = new BlockPos(-598, 100, 492);
    private static final BlockPos FLOOR_POS = new BlockPos(-601, 250, 488);
    private static final AABB BLAST_AREA = new AABB(-605, 246, 484, -596, 255, 493);

    private BallChecks() {}

    public static List<String> run(ServerLevel level, FakePlayer player) {
        List<String> checks = new ArrayList<>();
        Map<BlockPos, BlockState> snapshot = new LinkedHashMap<>();
        Set<UUID> initialEntities = entityIds(level, BLAST_AREA);
        try {
            if (!initialEntities.isEmpty()) throw new IllegalStateException("ball blast fixture area contains existing entities");
            guardAndSnapshot(level, snapshot);
            throwFromHand(level, player, checks);
            brewThree(level, checks);
            bounceAndProtect(level, checks);
            return checks;
        } finally {
            for (Entity entity : level.getEntitiesOfClass(Entity.class, BLAST_AREA,
                    entity -> !initialEntities.contains(entity.getUUID()))) entity.discard();
            for (Map.Entry<BlockPos, BlockState> entry : snapshot.entrySet()) {
                if (!level.getBlockState(entry.getKey()).equals(entry.getValue())) {
                    BlockState original = entry.getValue();
                    level.setBlock(entry.getKey(), original, Block.UPDATE_ALL);
                }
            }
        }
    }

    private static void throwFromHand(ServerLevel level, FakePlayer player, List<String> checks) {
        int selected = player.getInventory().getSelectedSlot();
        ItemStack previous = player.getInventory().getItem(selected).copy();
        Vec3 oldPosition = player.position();
        float oldYaw = player.getYRot();
        float oldPitch = player.getXRot();
        boolean oldCreative = player.getAbilities().instabuild;
        try {
            player.setPos(-600.5, 251.0, 488.5);
            player.setYRot(0.0F);
            player.setXRot(0.0F);
            player.getInventory().setItem(selected, new ItemStack(Content.OBSCENE_BALL));
            player.getAbilities().instabuild = false;
            Set<UUID> beforeSurvivalThrow = entityIds(level, BLAST_AREA);
            InteractionResult survivalResult = ((ObsceneBallItem)Content.OBSCENE_BALL)
                    .use(level, player, InteractionHand.MAIN_HAND);
            ItemEntity survivalBall = newBall(level, beforeSurvivalThrow);
            boolean survivalOkay = survivalResult == InteractionResult.SUCCESS
                    && player.getInventory().getItem(selected).isEmpty()
                    && survivalBall != null && Math.abs(survivalBall.getDeltaMovement().length() - 1.5) < 1.0E-6;
            if (survivalBall != null) survivalBall.discard();
            if (!survivalOkay) throw new AssertionError("survival right-click did not consume one ball and throw an item entity at speed 1.5");

            player.getInventory().setItem(selected, new ItemStack(Content.OBSCENE_BALL));
            player.getAbilities().instabuild = true;
            Set<UUID> beforeCreativeThrow = entityIds(level, BLAST_AREA);
            InteractionResult creativeResult = ((ObsceneBallItem)Content.OBSCENE_BALL)
                    .use(level, player, InteractionHand.MAIN_HAND);
            ItemEntity creativeBall = newBall(level, beforeCreativeThrow);
            boolean creativeOkay = creativeResult == InteractionResult.SUCCESS
                    && player.getInventory().getItem(selected).getCount() == 1 && creativeBall != null;
            if (creativeBall != null) creativeBall.discard();
            if (!creativeOkay) throw new AssertionError("creative right-click consumed the held ball or did not throw an item entity");
            checks.add("right-click throws a collectible item entity at speed 1.5 and consumes only outside creative");
        } finally {
            player.getInventory().setItem(selected, previous);
            player.getAbilities().instabuild = oldCreative;
            player.setPos(oldPosition.x, oldPosition.y, oldPosition.z);
            player.setYRot(oldYaw);
            player.setXRot(oldPitch);
        }
    }

    private static ItemEntity newBall(ServerLevel level, Set<UUID> existing) {
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, BLAST_AREA,
                candidate -> !existing.contains(candidate.getUUID())
                        && candidate.getItem().getItem() instanceof ObsceneBallItem)) return entity;
        return null;
    }

    private static void guardAndSnapshot(ServerLevel level, Map<BlockPos, BlockState> snapshot) {
        for (BlockPos pos : List.of(BREWING_POS, FLOOR_POS)) {
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                throw new IllegalStateException("ball fixture chunk is not already loaded: " + pos);
            }
            BlockState state = level.getBlockState(pos);
            if (!state.isAir()) throw new IllegalStateException("ball fixture position is occupied: " + pos + " = " + state);
            snapshot.put(pos.immutable(), state);
        }
        for (int x = -605; x <= -597; x++) for (int y = 246; y <= 254; y++) for (int z = 484; z <= 492; z++) {
            BlockPos pos = new BlockPos(x, y, z);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                throw new IllegalStateException("ball blast fixture chunk is not already loaded: " + pos);
            }
            BlockState state = level.getBlockState(pos);
            if (!state.isAir()) throw new IllegalStateException("ball blast area is occupied: " + pos + " = " + state);
            snapshot.put(pos, state);
        }
    }

    private static void brewThree(ServerLevel level, List<String> checks) {
        level.setBlock(BREWING_POS, Blocks.BREWING_STAND.defaultBlockState(), Block.UPDATE_ALL);
        if (!(level.getBlockEntity(BREWING_POS) instanceof BrewingStandBlockEntity stand)) {
            throw new IllegalStateException("ball brewing stand block entity missing");
        }
        ItemStack input = new ItemStack(Content.DRILLING_SUSPENSION);
        ItemStack fuel = new ItemStack(Items.BLAZE_POWDER);
        boolean accepted = stand.canPlaceItem(0, input) && stand.canPlaceItem(1, input) && stand.canPlaceItem(2, input)
                && stand.canPlaceItem(3, new ItemStack(Items.SLIME_BALL)) && stand.canPlaceItem(4, fuel);
        if (!accepted) throw new AssertionError("native stand did not accept the recipe input, reagent, or fuel items");
        for (int slot = 0; slot < 3; slot++) stand.setItem(slot, input.copy());
        stand.setItem(3, new ItemStack(Items.SLIME_BALL));
        stand.setItem(4, fuel);

        CompoundTag saved = stand.saveWithoutMetadata(level.registryAccess());
        saved.putLong(CLOCK_KEY, level.getGameTime() - MACHINE_AGE);
        stand.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
        BrewingStandBlockEntity.serverTick(level, BREWING_POS, level.getBlockState(BREWING_POS), stand);

        boolean threeBalls = true;
        for (int slot = 0; slot < 3; slot++) {
            threeBalls &= stand.getItem(slot).getItem() instanceof ObsceneBallItem
                    && stand.getItem(slot).getCount() == 1;
        }
        if (!threeBalls) throw new AssertionError("native brew did not turn three drilling suspensions into three balls: "
                + stand.getItem(0) + ", " + stand.getItem(1) + ", " + stand.getItem(2));
        checks.add("native brewing recipe accepts three suspension inputs and produces three obscene balls");
    }

    private static void bounceAndProtect(ServerLevel level, List<String> checks) {
        level.setBlock(FLOOR_POS, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        ItemEntity ball = new ItemEntity(level, -600.5, 251.0, 488.5, new ItemStack(Content.OBSCENE_BALL));
        ball.setDeltaMovement(0.0, -0.35, 0.0);
        if (!level.addFreshEntity(ball)) throw new IllegalStateException("ball entity could not be added to fixture world");

        boolean bounced = false;
        for (int tick = 0; tick < 20 && !bounced; tick++) {
            ball.tick();
            bounced = ball.getDeltaMovement().y > 0.25;
        }
        if (!bounced || ball.isRemoved() || ball.getItem().getItem() != Content.OBSCENE_BALL) {
            throw new AssertionError("ball did not survive a native floor impact with an upward random bounce");
        }
        double afterBounceY = ball.getY();
        ball.tick();
        if (ball.getY() <= afterBounceY + 1.0E-6) {
            throw new AssertionError("ball did not continue moving away from the contacted floor on its next native tick");
        }

        ItemEntity externalSource = new ItemEntity(level, -600.5, 251.0, 488.5, new ItemStack(Items.STONE));
        Vec3 beforeExternalBlast = ball.getDeltaMovement();
        level.explode(externalSource, -600.5, 251.0, 488.5, 2.0F, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
        if (ball.isRemoved() || ball.getItem().getItem() != Content.OBSCENE_BALL
                || ball.getDeltaMovement().distanceToSqr(beforeExternalBlast) > 1.0E-12) {
            throw new AssertionError("ball was removed or affected by a separate native explosion");
        }
        checks.add("obscene ball bounces on block impact and survives its own and external explosions");
    }

    private static Set<UUID> entityIds(ServerLevel level, AABB bounds) {
        Set<UUID> ids = new HashSet<>();
        for (Entity entity : level.getEntitiesOfClass(Entity.class, bounds, ignored -> true)) ids.add(entity.getUUID());
        return ids;
    }
}
