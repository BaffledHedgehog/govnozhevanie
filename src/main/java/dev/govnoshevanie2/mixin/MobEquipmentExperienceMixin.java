package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Base species reward, before native random equipment bonuses. */
@Mixin(Mob.class)
public interface MobEquipmentExperienceMixin {
    @Accessor("xpReward") int govnoshevanie2$baseExperience();
}
