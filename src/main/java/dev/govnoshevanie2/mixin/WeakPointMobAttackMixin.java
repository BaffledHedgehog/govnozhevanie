package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.WeakPoints;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Mob.class)
abstract class WeakPointMobAttackMixin {
    @WrapMethod(method = "doHurtTarget")
    private boolean gv2$weakPointMelee(ServerLevel world, Entity target, Operation<Boolean> original) {
        var mob = (Mob) (Object) this;
        if (WeakPoints.stunned(mob)) return false;
        try (var ignored = WeakPoints.melee(mob, target)) { return original.call(world, target); }
    }
}
