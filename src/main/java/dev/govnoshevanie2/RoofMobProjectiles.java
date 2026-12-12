package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/** Redirects a native projectile collision onto a roof player before hit selection. */
public final class RoofMobProjectiles {
    private static final AttachmentType<Long> LAST_REDIRECT_TICK =
            AttachmentRegistry.create(Govnoshevanie2.id("roof_projectile_redirect_tick"));
    private static final double MAX_SEGMENT_LENGTH = 96.0;
    private static final int MAX_TOUCHED_CHUNKS = 16;
    private static final int MAX_MOBS_PER_SEGMENT = 16;

    private RoofMobProjectiles() {}

    /** Called from ProjectileUtil at the start of its native entity-hit search. */
    public static void beforeHit(Level world, Entity movingEntity, Vec3 from, Vec3 to,
                                 Predicate<Entity> nativeCanHit, float nativeMargin,
                                 ClipContext.Block blockMode) {
        if (!(movingEntity instanceof Projectile projectile) || !(world instanceof ServerLevel level)
                || !projectile.isAlive() || world.isClientSide()
                || !lineChunksLoaded(level, from, to)) return;

        if (blockMode != null) {
            BlockHitResult blockHit = level.clipIncludingBorder(new ClipContext(from, to, blockMode,
                    ClipContext.Fluid.NONE, projectile));
            if (blockHit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) to = blockHit.getLocation();
        }
        if (from.distanceToSqr(to) > MAX_SEGMENT_LENGTH * MAX_SEGMENT_LENGTH) return;

        long gameTime = level.getGameTime();
        var attachment = (AttachmentTarget) projectile;
        if (attachment.getAttachedOrElse(LAST_REDIRECT_TICK, Long.MIN_VALUE) == gameTime) return;

        AABB path = box(from, to).inflate(projectile.getBbWidth() * 0.5 + 0.75,
                projectile.getBbHeight() * 0.5 + 0.75, projectile.getBbWidth() * 0.5 + 0.75);
        var mobs = level.getEntitiesOfClass(Enderman.class, path, enderman ->
                Inverman.isInverman(enderman) && enderman.isAlive()
                        && enderman.level().dimension() == Level.NETHER);
        Enderman hitMob = null;
        Vec3 mobImpact = null;
        double closestAlongPath = Double.POSITIVE_INFINITY;
        for (int i = 0, checked = 0; i < mobs.size() && checked < MAX_MOBS_PER_SEGMENT; i++) {
            Enderman candidate = mobs.get(i);
            if (candidate == null || candidate.isRemoved()) continue;
            checked++;
            var contact = candidate.getBoundingBox().inflate(nativeMargin).clip(from, to);
            if (contact.isEmpty()) continue;
            Vec3 point = contact.get();
            double along = point.distanceToSqr(from);
            if (along < closestAlongPath) {
                closestAlongPath = along;
                hitMob = candidate;
                mobImpact = point;
            }
        }
        if (hitMob == null || mobImpact == null) return;

        // ProjectileUtil gives this hook the segment ending at its native block clip point.
        for (ServerPlayer player : level.players()) {
            if (Inverman.isEligiblePlayer(player) && nativeCanHit.test(player)
                    && player.getBoundingBox().intersects(from, mobImpact)) return;
        }
        ServerPlayer nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (ServerPlayer player : level.players()) {
            if (!Inverman.isEligiblePlayer(player) || !nativeCanHit.test(player)) continue;
            double distance = player.distanceToSqr(hitMob);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = player;
            }
        }
        if (nearest == null) return;

        Vec3 destination = findSafePointOnPath(level, nearest, from, mobImpact, nativeMargin);
        if (destination == null) return;
        Vec3 departure=nearest.position();
        if (!nearest.teleportTo(level, destination.x, destination.y, destination.z,
                java.util.Set.of(), nearest.getYRot(), nearest.getXRot(), true)) return;
        InvermanSounds.teleportAt(level,departure);
        InvermanSounds.teleportAt(level,nearest.position());
        nearest.fallDistance = 0.0F;
        attachment.setAttached(LAST_REDIRECT_TICK, gameTime);
    }

    private static Vec3 findSafePointOnPath(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 hitPoint,
                                            float nativeMargin) {
        Vec3 segment = hitPoint.subtract(from);
        double length = segment.length();
        int samples = Math.max(1, Math.min(128, (int) Math.ceil(length / 0.35)));
        for (int i = 0; i <= samples; i++) {
            Vec3 point = from.add(segment.scale((double) i / samples));
            double feetY = Math.max(128.0, point.y - player.getBbHeight() * 0.5);
            Vec3 destination = new Vec3(point.x, feetY, point.z);
            AABB playerBox = player.getBoundingBox().move(destination.x - player.getX(),
                    destination.y - player.getY(), destination.z - player.getZ());
            var playerContact = playerBox.inflate(nativeMargin).clip(from, hitPoint);
            if (playerContact.isPresent()
                    && playerContact.get().distanceToSqr(from) < hitPoint.distanceToSqr(from) - 1.0E-6
                    && collisionFree(level, player, playerBox)) return destination;
        }
        return null;
    }

    private static boolean collisionFree(ServerLevel level, ServerPlayer player, AABB box) {
        return box.minY >= level.getMinY() && box.maxY <= level.getMaxY()
                && level.getWorldBorder().isWithinBounds(box) && lineChunksLoaded(level,
                new Vec3(box.minX, box.minY, box.minZ), new Vec3(box.maxX, box.maxY, box.maxZ))
                && level.noCollision(player, box);
    }

    private static boolean lineChunksLoaded(ServerLevel level, Vec3 from, Vec3 to) {
        AABB path = box(from, to).inflate(1.0);
        int minChunkX = ((int) Math.floor(path.minX)) >> 4;
        int maxChunkX = ((int) Math.floor(Math.nextDown(path.maxX))) >> 4;
        int minChunkZ = ((int) Math.floor(path.minZ)) >> 4;
        int maxChunkZ = ((int) Math.floor(Math.nextDown(path.maxZ))) >> 4;
        long columns = (long) (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1);
        if (columns <= 0 || columns > MAX_TOUCHED_CHUNKS) return false;
        for (int x = minChunkX; x <= maxChunkX; x++) {
            for (int z = minChunkZ; z <= maxChunkZ; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    private static AABB box(Vec3 first, Vec3 second) {
        return new AABB(Math.min(first.x, second.x), Math.min(first.y, second.y), Math.min(first.z, second.z),
                Math.max(first.x, second.x), Math.max(first.y, second.y), Math.max(first.z, second.z));
    }
}
