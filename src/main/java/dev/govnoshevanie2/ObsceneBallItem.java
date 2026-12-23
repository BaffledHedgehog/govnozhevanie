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
    private static final net.minecraft.world.level.ExplosionDamageCalculator WATER_SHIELD =
            new net.minecraft.world.level.ExplosionDamageCalculator() {
                @Override public boolean shouldBlockExplode(net.minecraft.world.level.Explosion explosion,
                        net.minecraft.world.level.BlockGetter blocks, net.minecraft.core.BlockPos pos,
                        net.minecraft.world.level.block.state.BlockState state, float remainingPower) {
                    return false;
                }
            };

    public ObsceneBallItem(Properties properties) {
        super(properties, Items.AMETHYST_SHARD, true);
    }

    /** Native dispensers place items below the center, inside a waterlogged bottom slab. */
    public static void prepareWaterloggedSpawn(ItemEntity ball) {
        if(!(ball.level() instanceof ServerLevel level)||!(ball.getItem().getItem() instanceof ObsceneBallItem))return;
        var cell=net.minecraft.core.BlockPos.containing(ball.position());
        var chunk=level.getChunkSource().getChunkNow(cell.getX()>>4,cell.getZ()>>4);
        if(chunk==null||!chunk.getFluidState(cell).is(net.minecraft.tags.FluidTags.WATER)
                ||level.noCollision(ball,ball.getBoundingBox()))return;
        double epsilon=1.0E-4,half=ball.getBbWidth()*.5,height=ball.getBbHeight();
        double minX=cell.getX()+half+epsilon,maxX=cell.getX()+1-half-epsilon;
        double minZ=cell.getZ()+half+epsilon,maxZ=cell.getZ()+1-half-epsilon;
        double minY=cell.getY()+epsilon,maxY=cell.getY()+1-height-epsilon;
        var heights=new java.util.ArrayList<Double>();
        heights.add(ball.getY());heights.add(minY);heights.add(maxY);
        for(var box:chunk.getBlockState(cell).getCollisionShape(level,cell,
                net.minecraft.world.phys.shapes.CollisionContext.of(ball)).toAabbs()){
            heights.add(cell.getY()+box.maxY+epsilon);
            heights.add(cell.getY()+box.minY-height-epsilon);
        }
        double[] xs={net.minecraft.util.Mth.clamp(ball.getX(),minX,maxX),cell.getX()+.5,minX,maxX};
        double[] zs={net.minecraft.util.Mth.clamp(ball.getZ(),minZ,maxZ),cell.getZ()+.5,minZ,maxZ};
        Vec3 chosen=null;double nearest=Double.POSITIVE_INFINITY;
        for(double x:xs)for(double z:zs)for(double y:heights){
            if(y<minY||y>maxY)continue;
            var candidate=new Vec3(x,y,z);double distance=candidate.distanceToSqr(ball.position());
            if(distance>=nearest)continue;
            var bounds=ball.getBoundingBox().move(candidate.subtract(ball.position()));
            if(level.noCollision(ball,bounds)){chosen=candidate;nearest=distance;}
        }
        if(chosen!=null){ball.setPos(chosen);ball.noPhysics=false;}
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
        handleImpact(ball, incoming, blocked, ball.position());
    }

    public static void handleImpact(ItemEntity ball, Vec3 incoming, Vec3 blocked, Vec3 beforeMove) {
        if (!(ball.level() instanceof ServerLevel level)) return;
        boolean hitFloor = blocked.y != 0.0 && incoming.y < -1.0E-6;
        boolean hitCeiling = blocked.y != 0.0 && incoming.y > 1.0E-6;
        boolean hitWall = blocked.x != 0.0 || blocked.z != 0.0;
        if (!hitFloor && !hitCeiling && !hitWall) return;

        Vec3 center = explosionCenter(ball, beforeMove);
        var random = level.getRandom();
        double ox = random.nextDouble() * 0.12 - 0.06;
        double oy = random.nextDouble() * 0.12 - 0.06;
        double oz = random.nextDouble() * 0.12 - 0.06;
        // The entity can overlap water while its center is already in air, especially
        // beside a wall or waterlogged slab. Preserve fluid shielding for that case.
        level.explode(ball, null, wetAtImpact(level, ball) || waterAt(level, center) ? WATER_SHIELD : null, center,
                2.0F, false, Level.ExplosionInteraction.TNT);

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

    /** Bias toward the incoming cell, never across its outgoing collision face by random jitter. */
    static Vec3 explosionCenter(ItemEntity ball, Vec3 beforeMove) {
        var center = ball.position().add(0, ball.getBbHeight() * .5, 0);
        var cell = Vec3.atCenterOf(net.minecraft.core.BlockPos.containing(beforeMove));
        center = center.add(net.minecraft.util.Mth.clamp(cell.x - center.x, -.15, .15),
                net.minecraft.util.Mth.clamp(cell.y - center.y, -.15, .15),
                net.minecraft.util.Mth.clamp(cell.z - center.z, -.15, .15));
        if (ball.level() instanceof ServerLevel level) {
            // A hopper's dry bowl can receive the whole item in one movement.
            // A small nudge alone then leaves the blast inside the hopper cell.
            var incomingBox = ball.getBoundingBox().move(beforeMove.subtract(ball.position()));
            var water = touchedWater(level, incomingBox);
            if (water == null) {
                // Slow entry can spend more than one tick in the dry hopper bowl.
                // Its open top is still directly connected to the water cell above.
                var pocket = net.minecraft.core.BlockPos.containing(ball.position().add(0, ball.getBbHeight() * .5, 0));
                var chunk = level.getChunkSource().getChunkNow(pocket.getX() >> 4, pocket.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(pocket).getBlock()
                        instanceof net.minecraft.world.level.block.HopperBlock
                        && chunk.getFluidState(pocket.above()).is(net.minecraft.tags.FluidTags.WATER))
                    water = pocket.above();
            }
            if (water != null) {
                double height = level.getChunkSource().getChunkNow(water.getX() >> 4, water.getZ() >> 4)
                        .getFluidState(water).getHeight(level, water);
                double inset = Math.min(.01, height * .25);
                return new Vec3(net.minecraft.util.Mth.clamp(center.x, water.getX() + .01, water.getX() + .99),
                        net.minecraft.util.Mth.clamp(center.y, water.getY() + inset, water.getY() + height - inset),
                        net.minecraft.util.Mth.clamp(center.z, water.getZ() + .01, water.getZ() + .99));
            }
        }
        return center;
    }

    /** Inspect the current hitbox, not the pre-movement cached water flag. */
    static boolean wetAtImpact(ServerLevel level, ItemEntity ball) {
        return touchedWater(level, ball.getBoundingBox()) != null;
    }

    /** Current and incoming bounds together inspect at most sixteen loaded cells. */
    private static net.minecraft.core.BlockPos touchedWater(ServerLevel level, net.minecraft.world.phys.AABB bounds) {
        var box = bounds.deflate(1.0E-7);
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = (int)Math.floor(box.minX); x <= (int)Math.floor(box.maxX); x++)
            for (int z = (int)Math.floor(box.minZ); z <= (int)Math.floor(box.maxZ); z++) {
                var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                for (int y = (int)Math.floor(box.minY); y <= (int)Math.floor(box.maxY); y++) {
                    pos.set(x, y, z);
                    var fluid = chunk.getFluidState(pos);
                    if (fluid.is(net.minecraft.tags.FluidTags.WATER)
                            && box.minY < y + fluid.getHeight(level, pos)) return pos.immutable();
                }
            }
        return null;
    }

    private static boolean waterAt(ServerLevel level, Vec3 center) {
        var pos = net.minecraft.core.BlockPos.containing(center);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var fluid = chunk.getFluidState(pos);
        return fluid.is(net.minecraft.tags.FluidTags.WATER) && center.y < pos.getY() + fluid.getHeight(level, pos);
    }
}
