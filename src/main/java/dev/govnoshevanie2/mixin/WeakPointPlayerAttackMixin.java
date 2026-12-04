package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.WeakPoints;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
abstract class WeakPointPlayerAttackMixin {
    @WrapMethod(method = "attack")
    private void gv2$weakPointMelee(Entity target, Operation<Void> original) {
        var player = (Player) (Object) this;
        if (WeakPoints.stunned(player)) return;
        try (var ignored = WeakPoints.melee(player, target)) { original.call(target); }
    }
}
