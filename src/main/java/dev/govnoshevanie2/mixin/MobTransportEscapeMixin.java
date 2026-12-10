package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MobTransportEscape;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Checks a mob's own passenger state without retaining entities or scanning the world. */
@Mixin(Mob.class)
public abstract class MobTransportEscapeMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void govnoshevanie2$escapeCombatTransport(CallbackInfo ci) {
        MobTransportEscape.tick((Mob) (Object) this);
    }
}
