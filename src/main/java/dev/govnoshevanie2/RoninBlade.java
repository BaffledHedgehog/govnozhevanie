package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/** A warning has no damage. The subsequent three swept blade steps own their actual hits. */
final class RoninBlade implements AutoCloseable {
    private final Enderman owner;
    private final WorldEffect effect;
    private final ItemDisplayElement warning;
    private ItemDisplayElement blade;
    private Vector3f bladeOffset;
    private final Vec3 from, to, origin;
    private final Set<Integer> hits = new HashSet<>();
    private int age;
    RoninBlade(Enderman owner, Vec3 from, Vec3 to) {
        this.owner = owner; this.from = from; this.to = to;
        Vec3 delta = to.subtract(from);
        origin = from.add(0, Math.min(0, delta.y) - 2, 0);
        effect = new WorldEffect((ServerLevel) owner.level(), origin);
        warning = effect.model("ronin_warning_line", new Vector3f(2, 2, (float) delta.length()));
        warning.setLeftRotation(new Quaternionf().rotationTo(0, 0, 1,
                (float) delta.normalize().x, (float) delta.normalize().y, (float) delta.normalize().z));
        warning.setTranslation(from.add(delta.scale(.5)).subtract(origin).toVector3f());
        warning.setDisplaySize((float) delta.length() * 2 + 4, (float) Math.abs(delta.y) + 4);
        effect.tick(0);
    }
    boolean tick() {
        if (age >= RoninPatterns.WARNING_TICKS + RoninPatterns.SWEEP_TICKS) return true;
        if (age >= RoninPatterns.WARNING_TICKS) {
            int step = age - RoninPatterns.WARNING_TICKS;
            if (step == 0) {
                effect.holder.removeElement(warning);
                // Add a visible entity at launch, rather than a permanently
                // hidden display whose watcher predicate was evaluated earlier.
                Vec3 direction = to.subtract(from).normalize();
                var rotation = new Quaternionf().rotationTo(0, 1, 0,
                        (float) direction.x, (float) direction.y, (float) direction.z);
                bladeOffset = RoninPresentation.katanaOffset(rotation, owner.getScale());
                blade = effect.model("ronin_katana", RoninPresentation.katanaScale(owner.getScale()), display -> {
                    display.setLeftRotation(rotation);
                    display.setTranslation(from.subtract(origin).toVector3f().add(bladeOffset));
                    display.setDisplaySize((float) from.distanceTo(to) * 2 + 4, (float) Math.abs(to.y - from.y) + 4);
                    display.setInterpolationDuration(1); display.setTeleportDuration(1);
                });
                var state = Ronin.state(owner);
                if (state != null) state.bladeAttack();
            }
            Vec3 previous = from.lerp(to, step / 3.0), next = from.lerp(to, (step + 1) / 3.0);
            blade.setTranslation(next.subtract(origin).toVector3f().add(bladeOffset));
            blade.startInterpolationIfDirty();
            hit(owner, previous, next, .35, .35, 10, hits);
        }
        effect.tick(++age);
        return false;
    }
    static void hit(Enderman owner, Vec3 from, Vec3 to, double horizontalRadius, double verticalRadius,
                    float damage, Set<Integer> hitIds) {
        var level = (ServerLevel) owner.level();
        var bounds = new AABB(from, to).inflate(horizontalRadius, verticalRadius, horizontalRadius);
        var sweep = new RoninPatterns.Segment(new RoninPatterns.Vec3(from.x,from.y,from.z),
                new RoninPatterns.Vec3(to.x,to.y,to.z));
        for (var target : level.getEntitiesOfClass(LivingEntity.class, bounds,
                entity -> !(entity instanceof Enderman) && entity.isAlive() && !entity.isSpectator()
                        && !hitIds.contains(entity.getId()))) {
            var box = target.getBoundingBox().inflate(horizontalRadius, verticalRadius, horizontalRadius);
            if (RoninPatterns.intersects(sweep,new RoninPatterns.Box(box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ))) {
                hitIds.add(target.getId());
                target.hurtServer(level, level.damageSources().mobAttack(owner), damage);
            }
        }
    }
    @Override public void close() { effect.close(); }
}
