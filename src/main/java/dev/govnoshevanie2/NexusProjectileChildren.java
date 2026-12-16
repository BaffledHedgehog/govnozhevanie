package dev.govnoshevanie2;

import net.minecraft.world.entity.projectile.Projectile;

/** Causal context only while a managed projectile processes its native impact. */
public final class NexusProjectileChildren {
    private static final ThreadLocal<Projectile> IMPACT = new ThreadLocal<>();

    private NexusProjectileChildren() {}

    static Projectile parent() { return IMPACT.get(); }

    /** Mixin bridge; nesting restores the previous context even when native impact throws. */
    public static Projectile begin(Projectile projectile) {
        Projectile previous = IMPACT.get();
        boolean managed = false;
        for (String tag : projectile.entityTags()) {
            if (tag.startsWith("gv2_nexus_entity_")) { managed = true; break; }
        }
        if (managed && !projectile.level().isClientSide()) IMPACT.set(projectile);
        else IMPACT.remove();
        return previous;
    }

    public static void end(Projectile previous) {
        if (previous == null) IMPACT.remove();
        else IMPACT.set(previous);
    }
}
