package dev.govnoshevanie2.mixin;

import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Typed access for replacing a creation candidate's complete native component patch. */
@Mixin(ItemStack.class)
public interface ItemStackComponentsAccess {
    @Accessor("components") PatchedDataComponentMap gv2$components();
}
