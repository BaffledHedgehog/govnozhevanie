package dev.govnoshevanie2.probe.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Test-only access to the native equipment-drop path. */
@Mixin(net.minecraft.world.entity.Mob.class)
public interface MobEquipmentDropAccess {
    @Invoker("dropCustomDeathLoot")
    void gv2$dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit);

    @Invoker("getBaseExperienceReward")
    int gv2$baseExperienceReward(ServerLevel level);
}
