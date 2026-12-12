package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.BedrockZombifiedPiglin;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Zombie.class)
public abstract class BedrockZombifiedPiglinMeleeMixin {
    @WrapMethod(method = "doHurtTarget")
    private boolean gv2$knockbackOnAcceptedHit(ServerLevel level, Entity target, Operation<Boolean> original) {
        boolean accepted = original.call(level, target);
        if (accepted) BedrockZombifiedPiglin.applyHitKnockback((Entity)(Object)this, target);
        return accepted;
    }
}
