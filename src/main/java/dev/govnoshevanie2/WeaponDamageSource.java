package dev.govnoshevanie2;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;

/** Keep the casting weapon's enchantments when an ability resolves after a slot change. */
public final class WeaponDamageSource extends DamageSource {
    private final ItemStack weapon;
    public WeaponDamageSource(DamageSource original, ItemStack weapon) {
        super(original.typeHolder(), original.getDirectEntity(), original.getEntity());
        this.weapon = weapon.copy();
    }
    @Override public ItemStack getWeaponItem() { return weapon; }
}
