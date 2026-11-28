package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** The old native skeleton equipment visual, with persistent selection and server-owned danmaku. */
public final class CrimsonWitherSkeleton {
    private static final MobVariant VARIANT = new MobVariant("crimson_wither_skeleton", "crimson_health_initialized", EntityTypes.WITHER_SKELETON);
    private static final IdentityHashMap<ServerLevel, IdentityHashMap<WitherSkeleton, State>> ACTIVE = new IdentityHashMap<>();
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            Govnoshevanie2.id("entities/crimson_wither_skeleton"));
    private CrimsonWitherSkeleton() {}
    public static boolean isCrimson(Entity entity) { return VARIANT.matches(entity); }
    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }

    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof WitherSkeleton skeleton) || !VARIANT.select(skeleton)) return;
        VARIANT.health(skeleton, 60);
        var head = new ItemStack(Items.STICK);
        head.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_skeleton_head"));
        var armor = new ItemStack(Items.STICK);
        armor.set(DataComponents.EQUIPPABLE, Equippable.builder(EquipmentSlot.CHEST)
                .setAsset(ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("crimson_wither_skeleton")))
                .setDamageOnHurt(false).build());
        skeleton.setItemSlot(EquipmentSlot.HEAD, head);
        skeleton.setItemSlot(EquipmentSlot.CHEST, armor);
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        skeleton.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        skeleton.setDropChance(EquipmentSlot.HEAD, 0);
        skeleton.setDropChance(EquipmentSlot.CHEST, 0);
        var states = ACTIVE.computeIfAbsent((ServerLevel) skeleton.level(), ignored -> new IdentityHashMap<>());
        var previous = states.put(skeleton, new State(skeleton));
        if (previous != null) previous.close();
    }

    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var states = ACTIVE.get(level);
            if (states == null) return;
            var iterator = states.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (entry.getKey().isRemoved() || !entry.getKey().isAlive()) { entry.getValue().close(); iterator.remove(); }
                else entry.getValue().tick();
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            var states = ACTIVE.get(level);
            if (states != null && entity instanceof WitherSkeleton skeleton) {
                var state = states.remove(skeleton);
                if (state != null) state.close();
            }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var states = ACTIVE.remove(level);
            if (states != null) states.values().forEach(State::close);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ACTIVE.clear());
    }

    private static CrimsonPatterns.Point point(Entity entity) {
        return new CrimsonPatterns.Point(entity.getX(), entity.getZ());
    }

    static final class State implements AutoCloseable {
        final WitherSkeleton skeleton;
        final ArrayList<CrimsonCircle> circles = new ArrayList<>();
        final ArrayList<Sequence> sequences = new ArrayList<>(2);
        final ArrayList<Decoration> decorations = new ArrayList<>(2);
        ServerPlayer target;
        int activeTicks, nextPattern;
        State(WitherSkeleton skeleton) { this.skeleton = skeleton; }

        void tick() {
            var victim = skeleton.getTarget() instanceof ServerPlayer player && player.isAlive()
                    && player.level() == skeleton.level() && !player.isCreative() && !player.isSpectator()
                    && !skeleton.isNoAi() ? player : null;
            if (victim == null) { close(); return; }
            if (target != victim) { close(); target = victim; }
            for (int i = circles.size() - 1; i >= 0; i--)
                if (circles.get(i).tick()) circles.remove(i).close();
            for (int i = decorations.size() - 1; i >= 0; i--)
                if (decorations.get(i).tick()) decorations.remove(i).close();
            if (activeTicks++ % 100 == 0) sequences.add(new Sequence(nextPattern++ % 7));
            for (int i = sequences.size() - 1; i >= 0; i--)
                if (sequences.get(i).tick(this)) sequences.remove(i);
        }

        void circle(CrimsonPatterns.Point at, double radius, double referenceY) {
            var center = AttackSurface.find((ServerLevel) skeleton.level(), new Vec3(at.x(), referenceY, at.z()));
            if (center != null) circles.add(new CrimsonCircle(skeleton, center, radius));
        }

        @Override public void close() {
            circles.forEach(CrimsonCircle::close); circles.clear();
            decorations.forEach(Decoration::close); decorations.clear();
            sequences.clear(); target = null; activeTicks = 0;
        }
    }

    private static final class Sequence {
        final int pattern;
        int age, emitted;
        double angle;
        CrimsonPatterns.Point triangleCenter;
        List<CrimsonPatterns.Point> chain;
        Sequence(int pattern) { this.pattern = pattern; }
        boolean tick(State state) {
            var player = state.target;
            var owner = state.skeleton;
            var random = owner.getRandom();
            int interval = switch (pattern) { case 1 -> 5; case 2, 6 -> 10; case 4 -> 4; case 5 -> 2; default -> 1; };
            if (age++ % interval != 0) return false;
            switch (pattern) {
                case 0 -> {
                    var center = point(player);
                    for (var offset : CrimsonPatterns.STAR) state.circle(center.add(offset), 2, player.getY());
                    state.decorations.add(new Decoration((ServerLevel) owner.level(), player.position()));
                    return true;
                }
                case 1 -> {
                    if (chain == null) {
                        var start = point(owner).add(CrimsonPatterns.polar(random.nextDouble() * Math.PI * 2,
                                Math.sqrt(random.nextDouble()) * 7));
                        if (start.distance(point(player)) > 21) {
                            double toward = Math.atan2(player.getZ() - owner.getZ(), player.getX() - owner.getX());
                            start = point(owner).add(CrimsonPatterns.polar(toward, 7));
                        }
                        int minimum = Math.clamp((int) Math.ceil(start.distance(point(player)) / 3), 2, 7);
                        chain = CrimsonPatterns.curvedChain(start, point(player), random.nextInt(minimum, 8), random.nextBoolean());
                    }
                    state.circle(chain.get(emitted++), 2, player.getY());
                    return emitted == 8;
                }
                case 2 -> {
                    for (var at : CrimsonPatterns.arc(point(owner), point(player), CrimsonPatterns.ARC_OFFSETS[emitted]))
                        state.circle(at, 2, player.getY());
                    return ++emitted == 8;
                }
                case 3 -> { state.circle(point(owner), 6, owner.getY()); return true; }
                case 4 -> {
                    var velocity = player.getKnownMovement();
                    state.circle(point(player).add(new CrimsonPatterns.Point(velocity.x * CrimsonCircle.CHARGE_TICKS,
                            velocity.z * CrimsonCircle.CHARGE_TICKS)), 2, player.getY());
                    return ++emitted == 20;
                }
                case 5 -> {
                    if (emitted == 0) angle = random.nextDouble() * Math.PI * 2;
                    if (emitted % 3 == 0) triangleCenter = point(player);
                    int triangle = emitted / 3;
                    state.circle(triangleCenter.add(CrimsonPatterns.polar(angle + Math.toRadians(triangle * 10)
                            + emitted % 3 * Math.PI * 2 / 3, CrimsonPatterns.triangleRadius(triangle))), 2, player.getY());
                    return ++emitted == 60;
                }
                default -> {
                    double x = Math.floor(player.getX()) + .5, z = Math.floor(player.getZ()) + .5;
                    for (double dx : new double[]{-1.5, 1.5}) for (double dz : new double[]{-1.5, 1.5})
                        state.circle(new CrimsonPatterns.Point(x + dx, z + dz), 2, player.getY());
                    return ++emitted == 8;
                }
            }
        }
    }

    private static final class Decoration implements AutoCloseable {
        final WorldEffect effect;
        int age;
        Decoration(ServerLevel level, Vec3 anchor) {
            var center = AttackSurface.find(level, anchor);
            if (center == null) center = anchor;
            effect = new WorldEffect(level, center);
            effect.model("crimson_ring", new Vector3f(20, 1, 20));
            for (int i = 0; i < 5; i++) {
                var from = CrimsonPatterns.STAR.get(i * 2);
                var to = CrimsonPatterns.STAR.get(((i + 2) % 5) * 2);
                var line = effect.model("crimson_line", new Vector3f((float) from.distance(to), 1, .04f));
                line.setTranslation(new Vector3f((float) (from.x() + to.x()) * .5f, 0, (float) (from.z() + to.z()) * .5f));
                line.setLeftRotation(new Quaternionf().rotationY((float) -Math.atan2(to.z() - from.z(), to.x() - from.x())));
            }
            effect.tick(0);
        }
        boolean tick() { effect.tick(++age); return age > CrimsonCircle.CHARGE_TICKS; }
        @Override public void close() { effect.close(); }
    }
}
