package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.Consumer;

/** Scoped routing for native item and experience drops produced by a machine break. */
public final class MiningDrops {
    private static final ThreadLocal<Deque<Scope>> SCOPES = new ThreadLocal<>();

    private MiningDrops() {}

    public static Scope open(ServerLevel level, Supplier<Vec3> dropPosition, Predicate<ItemStack> itemSink) {
        return open(level, dropPosition, null, itemSink);
    }

    public static Scope open(ServerLevel level, Supplier<Vec3> dropPosition, Supplier<Vec3> dropVelocity,
                             Predicate<ItemStack> itemSink) {
        return open(level, dropPosition, dropVelocity, itemSink, null);
    }

    private static Scope open(ServerLevel level, Supplier<Vec3> dropPosition, Supplier<Vec3> dropVelocity,
                              Predicate<ItemStack> itemSink, Consumer<net.minecraft.world.entity.ExperienceOrb> experienceSink) {
        Deque<Scope> scopes = SCOPES.get();
        if (scopes == null) {
            scopes = new ArrayDeque<>();
            SCOPES.set(scopes);
        }
        Scope scope = new Scope(level, dropPosition, dropVelocity, itemSink, experienceSink);
        scopes.push(scope);
        return scope;
    }

    public static Scope open(ServerLevel level, Vec3 dropPosition, Predicate<ItemStack> itemSink) {
        return open(level, () -> dropPosition, itemSink);
    }

    /** Captures drops from an isolated source level and transfers them into a real output level. */
    public static Scope openExternal(ServerLevel sourceLevel, Vec3 outputPosition,
                                     Predicate<ItemStack> itemSink, Consumer<net.minecraft.world.entity.ExperienceOrb> experienceSink) {
        return open(sourceLevel, () -> outputPosition, null, itemSink, experienceSink);
    }

    /** Returns true when the item entity should be cancelled after its stack was consumed. */
    public static boolean captureItemDrop(ItemEntity entity) {
        Scope scope = currentScope();
        if (scope == null || scope.level != entity.level()) return false;
        ItemStack stack = entity.getItem();
        if (scope.itemSink.test(stack)) return true;
        Vec3 position = scope.dropPosition.get();
        entity.setPos(position.x, position.y, position.z);
        entity.setDeltaMovement(scope.dropVelocity == null ? Vec3.ZERO : scope.dropVelocity.get());
        if (scope.dropVelocity != null) entity.syncVelocity = true;
        return false;
    }

    public static boolean captureExperienceDrop(net.minecraft.world.entity.ExperienceOrb orb) {
        Scope scope = currentScope();
        if (scope == null || scope.level != orb.level()) return false;
        if (scope.experienceSink != null) {
            scope.experienceSink.accept(orb);
            return true;
        }
        if (scope.dropVelocity != null) {
            orb.setDeltaMovement(scope.dropVelocity.get());
            orb.syncVelocity = true;
        }
        return false;
    }

    /** Redirects native XP before vanilla merges it with nearby orbs. */
    public static Vec3 captureExperienceOrigin(ServerLevel level, Vec3 original) {
        Scope scope = currentScope();
        return scope == null || scope.level != level ? original : scope.dropPosition.get();
    }

    private static Scope currentScope() {
        Deque<Scope> scopes = SCOPES.get();
        return scopes == null ? null : scopes.peek();
    }

    public static final class Scope implements AutoCloseable {
        private final ServerLevel level;
        private final Supplier<Vec3> dropPosition;
        private final Predicate<ItemStack> itemSink;
        private final Supplier<Vec3> dropVelocity;
        private final Consumer<net.minecraft.world.entity.ExperienceOrb> experienceSink;
        private boolean closed;

        private Scope(ServerLevel level, Supplier<Vec3> dropPosition, Supplier<Vec3> dropVelocity,
                      Predicate<ItemStack> itemSink, Consumer<net.minecraft.world.entity.ExperienceOrb> experienceSink) {
            this.level = level;
            this.dropPosition = dropPosition;
            this.itemSink = itemSink;
            this.dropVelocity = dropVelocity;
            this.experienceSink = experienceSink;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            Deque<Scope> scopes = SCOPES.get();
            if (scopes == null || scopes.peek() != this) {
                throw new IllegalStateException("Mining drop scopes closed out of order");
            }
            scopes.pop();
            if (scopes.isEmpty()) SCOPES.remove();
        }
    }
}
