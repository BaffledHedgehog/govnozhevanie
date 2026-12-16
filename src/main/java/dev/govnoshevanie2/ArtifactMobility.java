package dev.govnoshevanie2;

import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.WeakHashMap;
import java.util.Map;

/** Small server-side state for movement passives. No entity or chunk scans. */
public final class ArtifactMobility {
    private static final Map<ServerPlayer, JumpState> JUMPS = new WeakHashMap<>();
    private static final class JumpState { int used, allowance; boolean cycleStarted, airborneSeen; }
    private ArtifactMobility() {}

    /** Called before the native last-input value is updated, so presses are edge-triggered. */
    public static void input(ServerPlayer player, boolean jumping, boolean previouslyJumping) {
        JumpState state = JUMPS.get(player);
        double rating = ArtifactPassives.value(player, "extra_jumps");
        if (state == null && rating <= 0) return;
        if (!jumping || previouslyJumping || player.isSpectator() || !player.isAlive()
                || player.isFallFlying() || player.isPassenger() || player.isSwimming()) return;
        if (state == null) { state = new JumpState(); JUMPS.put(player, state); }
        if (!state.cycleStarted) {
            state.allowance = (int)Math.min(Integer.MAX_VALUE, ArtifactPassives.fractional(player, rating));
            state.cycleStarted = true;
        }
        if (player.onGround()) return;
        state.airborneSeen = true;
        if (state.used >= state.allowance) return;
        state.used++;
        player.jumpFromGround();
        player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    /** Called from the ServerPlayer tick hook. */
    public static void tick(ServerPlayer player) {
        control(player);
        JumpState state = JUMPS.get(player);
        if (state != null && (!player.isAlive() || player.isSpectator())) {
            JUMPS.remove(player);
        } else if (state != null && !player.onGround() && state.cycleStarted) {
            state.airborneSeen = true;
        } else if (state != null && player.onGround() && state.airborneSeen) {
            state.used = 0;
            state.allowance = 0;
            state.cycleStarted = false;
            state.airborneSeen = false;
        } else if (state != null && state.airborneSeen && ArtifactPassives.value(player, "extra_jumps") <= 0) {
            JUMPS.remove(player);
        }
    }

    private static void control(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.isInWater()) return;
        double air = ArtifactPassives.value(player, "air_control");
        double elytra = ArtifactPassives.value(player, "elytra_control");
        if (air <= 0 && (elytra <= 0 || !player.isFallFlying())) return;
        Vec3 velocity = player.getDeltaMovement();
        if (player.isFallFlying()) {
            if (elytra <= 0) return;
            Vec3 look = player.getLookAngle();
            double blend = 1 - 1 / (1 + elytra * 0.008);
            Vec3 adjusted = velocity.add(look.subtract(velocity).scale(blend));
            if (adjusted.distanceToSqr(velocity) > 1.0e-12) {
                player.setDeltaMovement(adjusted);
                syncControl(player);
            }
            return;
        }
        if (player.onGround() || air <= 0) return;
        var input = player.getLastClientInput();
        double forward = (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0);
        double side = (input.left() ? 1 : 0) - (input.right() ? 1 : 0);
        double length = Math.sqrt(forward * forward + side * side);
        if (length == 0) return;
        forward /= length; side /= length;
        double yaw = Math.toRadians(player.getYRot());
        double scale = air * 0.008;
        double x = -Math.sin(yaw) * forward + Math.cos(yaw) * side;
        double z = Math.cos(yaw) * forward + Math.sin(yaw) * side;
        Vec3 adjusted = velocity.add(x * scale, 0, z * scale);
        if (adjusted.distanceToSqr(velocity) > 1.0e-12) {
            player.setDeltaMovement(adjusted);
            syncControl(player);
        }
    }

    private static void syncControl(ServerPlayer player) {
        if (player.tickCount % 5 == 0) player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    /** Called sparsely for projectiles with an eligible player owner. */
    public static void home(Projectile projectile) {
        if (projectile.tickCount % 5 != 0 || !projectile.isAlive()
                || !(projectile.getOwner() instanceof ServerPlayer owner)) return;
        double rating = ArtifactPassives.value(owner, "projectile_homing");
        if (rating <= 0) return;
        var level = projectile.level();
        var box = projectile.getBoundingBox().inflate(16);
        LivingEntity target = level.getEntitiesOfClass(LivingEntity.class, box,
                candidate -> candidate.isAlive() && candidate != owner && candidate != projectile.getOwner()
                        && owner.canAttack(candidate))
                .stream().min(java.util.Comparator.comparingDouble(candidate -> projectile.distanceToSqr(candidate))).orElse(null);
        if (target == null) return;
        Vec3 velocity = projectile.getDeltaMovement();
        if (velocity.lengthSqr() < 1.0e-8) return;
        Vec3 direction = target.getBoundingBox().getCenter().subtract(projectile.position()).normalize();
        double blend = 1 - 1 / (1 + rating * 0.008);
        projectile.setDeltaMovement(velocity.normalize().lerp(direction, blend).normalize().scale(velocity.length()));
    }

    public static double gravity(Projectile projectile, double vanilla) {
        if (!(projectile.getOwner() instanceof ServerPlayer owner)) return vanilla;
        return vanilla * (1 - ArtifactPassives.probability(ArtifactPassives.value(owner, "projectile_gravity_reduction")));
    }

    public static float airDrag(Projectile projectile, float vanilla) {
        if (!(projectile.getOwner() instanceof ServerPlayer owner)) return vanilla;
        double reduction = ArtifactPassives.probability(ArtifactPassives.value(owner, "projectile_drag_reduction"));
        return (float)(vanilla + (1 - vanilla) * reduction);
    }

    public static int ricochetAllowance(Projectile projectile) {
        return projectile.getOwner() instanceof ServerPlayer owner
                ? ArtifactPassives.fractional(owner, ArtifactPassives.value(owner, "projectile_ricochets")) : 0;
    }

    public static boolean ricochet(Projectile projectile, BlockHitResult hit, int used, int allowance) {
        if (!(projectile.getOwner() instanceof ServerPlayer owner)
                || used >= allowance) return false;
        Vec3 normal = new Vec3(hit.getDirection().getStepX(), hit.getDirection().getStepY(), hit.getDirection().getStepZ());
        Vec3 velocity = projectile.getDeltaMovement();
        projectile.setDeltaMovement(velocity.subtract(normal.scale(2 * velocity.dot(normal))).scale(0.8));
        projectile.setPos(projectile.position().add(normal.scale(0.01)));
        return true;
    }

    public static int fireworkTicks(Projectile projectile) {
        return projectile.getOwner() instanceof ServerPlayer owner
                ? ArtifactPassives.fractional(owner,ArtifactPassives.value(owner, "firework_duration")*20) : 0;
    }
}
