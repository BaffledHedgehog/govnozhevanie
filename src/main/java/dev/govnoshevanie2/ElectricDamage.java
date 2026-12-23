package dev.govnoshevanie2;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;

/** Shared classification for network shocks, lightning and explicitly named electric types. */
public final class ElectricDamage {
    private ElectricDamage() {}
    public static boolean isElectric(DamageSource source){
        return source.is(DamageTypes.LIGHTNING_BOLT)
                ||source.typeHolder().unwrapKey().map(key->key.identifier().getPath().contains("electric")).orElse(false);
    }
}
