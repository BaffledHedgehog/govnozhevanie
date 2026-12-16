package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ArtifactAbilityPassives;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

public final class ArtifactAbilityMixins {
    @Mixin(ItemCooldowns.class)
    public static abstract class Cooldown {
        @ModifyVariable(method="addCooldown(Lnet/minecraft/resources/Identifier;I)V",at=@At("HEAD"),argsOnly=true)
        private int gv2$abilityCooldown(int ticks,@Local(argsOnly=true) Identifier group) {
            return ArtifactAbilityPassives.cooldown((ItemCooldowns)(Object)this,group,ticks);
        }
    }
}
