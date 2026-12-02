package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "net.minecraft.world.entity.monster.skeleton.AbstractSkeleton")
public interface SkeletonWeaponGoalAccess {
    @Invoker("reassessWeaponGoal")
    void gv2$reassessWeaponGoal();
}
