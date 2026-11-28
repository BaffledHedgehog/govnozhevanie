package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.decoration.Mannequin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Mannequin.class)
public interface MannequinAccessor {
    @Invoker("setHideDescription") void phaseleonHideDescription(boolean hide);
    @Invoker("setProfile") void gv2SetProfile(net.minecraft.world.item.component.ResolvableProfile profile);
    @Invoker("setImmovable") void gv2SetImmovable(boolean immovable);
}
