package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A throwable, collectible ball whose item entity explodes and bounces on impact. */
public final class ObsceneBallItem extends SimplePolymerItem {
    public ObsceneBallItem(Properties properties) {
        super(properties, Items.AMETHYST_SHARD, true);
    }

    public static boolean shouldConvertExpiredOrb(ItemEntity entity) {
        return entity.level() instanceof ServerLevel
                && entity.getAge() >= 5_999
                && !entity.hasPickUpDelay()
                && entity.getItem().getItem() instanceof ObsceneBallItem;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        float pitch = 0.8F / (level.getRandom().nextFloat() * 0.4F + 0.8F);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.SNOWBALL_THROW, SoundSource.NEUTRAL, 0.5F, pitch);
        if (!level.isClientSide()) {
            Vec3 direction = player.getLookAngle();
            Vec3 position = player.getEyePosition().add(direction.scale(0.6));
            ItemEntity ball = new ItemEntity(level, position.x, position.y, position.z,
                    held.copyWithCount(1));
            ball.setThrower(player);
            ball.setPickUpDelay(40);
            ball.setDeltaMovement(direction.scale(1.5));
            level.addFreshEntity(ball);
            player.gameEvent(net.minecraft.world.level.gameevent.GameEvent.PROJECTILE_SHOOT);
        }
        if (!player.getAbilities().instabuild) held.shrink(1);
        player.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(this));
        return InteractionResult.SUCCESS;
    }

    /** Invoked by the ItemEntity mixin at tick end after vanilla collision damping is complete. */
    public static void handleImpact(ItemEntity ball, Vec3 incoming, Vec3 blocked) {
        if (!(ball.level() instanceof ServerLevel level)) return;
        boolean hitFloor = blocked.y != 0.0 && incoming.y < -1.0E-6;
        boolean hitCeiling = blocked.y != 0.0 && incoming.y > 1.0E-6;
        boolean hitWall = blocked.x != 0.0 || blocked.z != 0.0;
        if (!hitFloor && !hitCeiling && !hitWall) return;

        Vec3 center = ball.position().add(0, ball.getBbHeight() * 0.5, 0);
        var random = level.getRandom();
        double ox = random.nextDouble() * 0.12 - 0.06;
        double oy = random.nextDouble() * 0.12 - 0.06;
        double oz = random.nextDouble() * 0.12 - 0.06;
        level.explode(ball, center.x + ox, center.y + oy, center.z + oz, 2.0F, Level.ExplosionInteraction.TNT);

        double bounceX = incoming.x;
        double bounceZ = incoming.z;
        double bounceY = incoming.y;
        if (hitFloor) bounceY = Math.abs(incoming.y) * 0.8;
        else if (hitCeiling) bounceY = -Math.abs(incoming.y) * 0.8;

        double randomX = random.nextDouble() * 2.0 - 1.0;
        double randomY = random.nextDouble() * 2.0 - 1.0;
        double randomZ = random.nextDouble() * 2.0 - 1.0;
        Vec3 blastDirection = new Vec3(-ox, -oy, -oz);
        if (blastDirection.lengthSqr() < 1.0E-8) blastDirection = new Vec3(randomX, randomY, randomZ);
        else blastDirection = blastDirection.normalize();
        Vec3 randomDirection = new Vec3(randomX, randomY, randomZ);
        if (randomDirection.lengthSqr() < 1.0E-8) randomDirection = new Vec3(1.0, 0.0, 0.0);
        Vec3 randomizedDirection = randomDirection.normalize().add(blastDirection);
        if (randomizedDirection.lengthSqr() < 1.0E-8) randomizedDirection = blastDirection;
        else randomizedDirection = randomizedDirection.normalize();
        double kick = 1.1;
        bounceX += randomizedDirection.x * kick;
        bounceY += randomizedDirection.y * kick;
        bounceZ += randomizedDirection.z * kick;
        if (hitFloor) bounceY = Math.max(bounceY, 0.35);
        if (hitCeiling) bounceY = Math.min(bounceY, -0.35);
        if (blocked.x != 0.0) bounceX = -Math.signum(incoming.x) * Math.max(Math.abs(bounceX), Math.abs(incoming.x) * 0.8);
        if (blocked.z != 0.0) bounceZ = -Math.signum(incoming.z) * Math.max(Math.abs(bounceZ), Math.abs(incoming.z) * 0.8);
        if (hitWall && !hitCeiling) bounceY = Math.max(bounceY, 0.25);
        ball.setDeltaMovement(bounceX, bounceY, bounceZ);
    }
}
