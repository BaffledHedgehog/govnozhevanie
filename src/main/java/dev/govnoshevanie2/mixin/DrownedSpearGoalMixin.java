package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.SpearUseGoal;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Distance-scaled gear can give drowned spears, which their native goals do not support. */
@Mixin(Drowned.class)
abstract class DrownedSpearGoalMixin extends Zombie {
    protected DrownedSpearGoalMixin(EntityType<? extends Zombie> type, Level level) { super(type, level); }

    @Inject(method = "addBehaviourGoals", at = @At("RETURN"))
    private void gv2$spearCombat(CallbackInfo ci) {
        var drowned = (Drowned)(Object)this;
        // Native water seeking retains equal-priority precedence; spear combat outranks melee.
        goalSelector.addGoal(1, new SpearUseGoal<>(drowned, 1, 1, 10, 2) {
            @Override public boolean canUse() {
                return drowned.okTarget(drowned.getTarget()) && super.canUse();
            }
            @Override public boolean canContinueToUse() {
                return drowned.okTarget(drowned.getTarget()) && super.canContinueToUse();
            }
        });
    }
}
