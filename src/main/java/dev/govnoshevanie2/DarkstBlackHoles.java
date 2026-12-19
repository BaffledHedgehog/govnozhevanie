package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;

/** Skywars lens/disk, conservative block relocation and living-target pull. */
public final class DarkstBlackHoles {
    private static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            Govnoshevanie2.id("darkst_black_hole"));
    private static final Map<ServerLevel, ArrayList<Hole>> HOLES = new IdentityHashMap<>();
    private static final Map<ServerPlayer, View[]> VIEWS = new IdentityHashMap<>();
    private static final double RADIUS = Math.sqrt(552), INFLUENCE = 48;
    private static final int MAX_PER_LEVEL = 64, SLOTS = 16;
    // Schwarzschild shadow radius is 3*sqrt(3)/2 times the event-horizon radius.
    static final float SHADOW_SCALE = (float)(2 / (3 * Math.sqrt(3)));
    private DarkstBlackHoles() {}
    static int activeCount(ServerLevel level) {
        var holes = HOLES.get(level);
        return holes == null ? 0 : holes.size();
    }

    public static void initialize() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((target, source, amount) ->
                !(source.is(DAMAGE) || source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                        && source.getEntity() instanceof Ghast ghast && Darkst.isDarkst(ghast))
                        || !(target instanceof Ghast) && (target instanceof Mob || target instanceof Player));
        ServerTickEvents.END_LEVEL_TICK.register(DarkstBlackHoles::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (View[] slots : VIEWS.values()) for (View view : slots) if (view != null) view.close();
            VIEWS.clear(); HOLES.clear();
        });
    }

    public static void fire(Ghast owner, Vec3 start, Vec3 direction) {
        if (!(owner.level() instanceof ServerLevel level) || direction.lengthSqr() < 1E-10) return;
        var holes = HOLES.computeIfAbsent(level, key -> new ArrayList<>());
        if (holes.size() >= MAX_PER_LEVEL) return;
        holes.add(new Hole(owner, start, direction.normalize()));
    }

    private static void tick(ServerLevel level) {
        var holes = HOLES.get(level);
        if (holes == null) return;
        var movedBlocks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (var iterator = holes.iterator(); iterator.hasNext();) {
            Hole hole = iterator.next();
            if (!hole.tick()) iterator.remove();
            else if (hole.collapse < 0) DarkstBlockPull.tick(level, hole.point, movedBlocks);
        }
        for (ServerPlayer viewer : level.players()) refresh(viewer, holes);
        for (var iterator = VIEWS.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            if (entry.getKey().hasDisconnected() || entry.getKey().isRemoved()
                    || entry.getKey().level() != level && !HOLES.containsKey(entry.getKey().level())) {
                for (View view : entry.getValue()) if (view != null) view.close();
                iterator.remove();
            }
        }
        if (holes.isEmpty()) HOLES.remove(level);
    }

    private static void refresh(ServerPlayer viewer, ArrayList<Hole> holes) {
        View[] views = VIEWS.get(viewer);
        if (views == null && holes.isEmpty()) return;
        if (views == null) { views = new View[SLOTS]; VIEWS.put(viewer, views); }
        var wanted = new ArrayList<Hole>(SLOTS);
        for (Hole hole : holes) {
            double distance = viewer.getEyePosition().distanceToSqr(hole.point);
            if (distance > 192 * 192) continue;
            int index = 0;
            while (index < wanted.size() && viewer.getEyePosition().distanceToSqr(wanted.get(index).point) <= distance) index++;
            if (index < SLOTS) { wanted.add(index, hole); if (wanted.size() > SLOTS) wanted.removeLast(); }
        }
        for (int i = 0; i < SLOTS; i++) if (views[i] != null && !wanted.contains(views[i].hole)) {
            views[i].close(); views[i] = null;
        }
        for (Hole hole : wanted) {
            boolean present = false;
            for (View view : views) if (view != null && view.hole == hole) { present = true; break; }
            if (present) continue;
            for (int i = 0; i < SLOTS; i++) if (views[i] == null) { views[i] = new View(viewer, hole, i); break; }
        }
        boolean used = false;
        for (View view : views) if (view != null) { view.update(); used = true; }
        if (!used) VIEWS.remove(viewer);
    }

    static final class Hole {
        final Ghast owner;
        final ServerLevel level;
        final Vec3 direction;
        // Native projectile attribution/defence without spawning a second visible entity.
        final net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball sourceEntity;
        Vec3 point;
        int age, collapse = -1;
        double speed;
        Hole(Ghast owner, Vec3 point, Vec3 direction) {
            this.owner = owner; this.level = (ServerLevel)owner.level(); this.point = point; this.direction = direction;
            sourceEntity = new net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball(level, owner,
                    direction, 0);
            sourceEntity.setPos(point);
            speed = sourceEntity.getDeltaMovement().length() * 3;
        }
        float radius() { return collapse < 0 ? 1f : Math.max(.001f, collapse / 10f); }
        boolean tick() {
            if (++age > 1200 || level.getChunkSource().getChunkNow(BlockPos.containing(point).getX() >> 4,
                    BlockPos.containing(point).getZ() >> 4) == null) return false;
            if (collapse >= 0) return --collapse > 0;
            speed = (speed + .3) * .95f;
            Vec3 next = point.add(direction.scale(speed));
            // Swept volume, not endpoint-only collision: accelerated holes cannot skip thin bedrock.
            var sweep = new AABB(point, next).inflate(1.0);
            Vec3 bedrockHit = null;
            double nearestHit = Double.POSITIVE_INFINITY;
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(sweep.minX, sweep.minY, sweep.minZ),
                    BlockPos.containing(sweep.maxX, sweep.maxY, sweep.maxZ))) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
                if (level.getBlockState(pos).is(Blocks.BEDROCK)) {
                    AABB bounds = new AABB(pos).inflate(1);
                    Vec3 contact = bounds.contains(point) ? point : bounds.clip(point, next).orElse(null);
                    if (contact != null && contact.distanceToSqr(point) < nearestHit) {
                        bedrockHit = contact;
                        nearestHit = contact.distanceToSqr(point);
                    }
                }
            }
            if (bedrockHit != null) { point = bedrockHit; collapse = 10; return true; }
            // Native fireball acceleration/inertia, with all displacement multiplied by three.
            Vec3 previous = point;
            sourceEntity.setPos(previous);
            sourceEntity.setDeltaMovement(next.subtract(previous));
            RoofMobProjectiles.beforeHit(level, sourceEntity, previous, next,
                    entity -> entity instanceof LivingEntity, .3f, null);
            point = next;
            sourceEntity.setPos(point);
            DamageSource source = level.damageSources().mobAttack(owner);
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(previous, point).inflate(INFLUENCE), entity -> entity.isAlive() && !entity.isSpectator()
                            && (entity instanceof Mob || entity instanceof Player) && !(entity instanceof Ghast)
                            && !(entity instanceof Player player && player.isCreative()))) {
                // Swept closest point prevents a fast projectile tunnelling through a target.
                Vec3 middle = target.getBoundingBox().getCenter();
                Vec3 segment = point.subtract(previous);
                double along = segment.lengthSqr() < 1E-12 ? 0 : Math.clamp(middle.subtract(previous).dot(segment) / segment.lengthSqr(), 0, 1);
                Vec3 nearest = previous.add(segment.scale(along));
                AABB box = target.getBoundingBox();
                double dx = Math.max(box.minX - nearest.x, Math.max(0, nearest.x - box.maxX));
                double dy = Math.max(box.minY - nearest.y, Math.max(0, nearest.y - box.maxY));
                double dz = Math.max(box.minZ - nearest.z, Math.max(0, nearest.z - box.maxZ));
                if (dx * dx + dy * dy + dz * dz <= 25) target.hurtServer(level, source, 10);
                Vec3 offset = point.subtract(target.position());
                double distance = offset.length();
                if (distance < 1E-6 || distance > INFLUENCE || distance > RADIUS
                        && target instanceof ServerPlayer player && !player.getLastClientInput().equals(net.minecraft.world.entity.player.Input.EMPTY)) continue;
                double force = distance <= RADIUS ? .24 : .012 * Math.max(0, (INFLUENCE - distance) / (INFLUENCE - RADIUS));
                target.setDeltaMovement(target.getDeltaMovement().add(offset.scale(force / distance)));
                target.needsSync = true;
                if (target instanceof ServerPlayer player) player.connection.send(new ClientboundSetEntityMotionPacket(player));
            }
            return true;
        }
    }

    private static final class View implements AutoCloseable {
        final Hole hole;
        final ElementHolder holder = new ElementHolder();
        final ItemDisplayElement display;
        final ServerPlayer viewer;
        View(ServerPlayer viewer, Hole hole, int slot) {
            this.viewer = viewer; this.hole = hole;
            var model = new ItemStack(Items.PAPER);
            model.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("darkst_black_hole"));
            display = new ItemDisplayElement(model);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setDisplaySize(0, 0); display.setViewRange(64);
            display.setGlowing(true); display.setGlowColorOverride(0xB14A00 + slot);
            display.setTeleportDuration(1); display.setInterpolationDuration(1);
            display.setLeftRotation(new Quaternionf().rotateZ((float)Math.toRadians(-20))
                    .rotateX((float)Math.toRadians(18)));
            holder.addElement(display);
            new ManualAttachment(holder, hole.level, () -> hole.point);
            holder.startWatching(viewer);
        }
        void update() {
            if (!viewer.connection.hasClientLoaded()) { holder.stopWatching(viewer); return; }
            holder.startWatching(viewer);
            display.setScale(new Vector3f(SHADOW_SCALE * hole.radius()));
            display.startInterpolation(); holder.tick();
        }
        public void close() { holder.destroy(); }
    }
}
