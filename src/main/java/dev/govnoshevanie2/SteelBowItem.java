package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Native bow pipeline with a 30-tick full draw and 2.5x launch velocity. */
public final class SteelBowItem extends BowItem implements PolymerItem {
    private static final int DRAW_TICKS = 30;
    private static final float VELOCITY_SCALE = 2.5f;

    public SteelBowItem(Properties properties) { super(properties); }

    @Override public boolean releaseUsing(ItemStack bow, Level level, LivingEntity user, int remaining) {
        int elapsed = getUseDuration(bow, user) - remaining;
        int vanillaElapsed = normalizeDrawTicks(elapsed);
        int adjustedRemaining = getUseDuration(bow, user) - vanillaElapsed;
        return super.releaseUsing(bow, level, user, adjustedRemaining);
    }

    @Override protected void shootProjectile(LivingEntity shooter, Projectile projectile, int index,
                                              float velocity, float inaccuracy, float angle,
                                              LivingEntity target) {
        // Preserve vanilla's partial-draw curve and scale the resulting launch velocity once.
        super.shootProjectile(shooter, projectile, index, scaledProjectileVelocity(velocity), inaccuracy, angle, target);
    }

    static int normalizeDrawTicks(int elapsedTicks) {
        return Math.min(20, Math.max(0, elapsedTicks) * 20 / DRAW_TICKS);
    }

    static float scaledProjectileVelocity(float vanillaVelocity) { return vanillaVelocity * VELOCITY_SCALE; }

    @Override public int getUseDuration(ItemStack stack, LivingEntity entity) { return 72_000; }
    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.BOW; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("steel_bow");
    }
}
