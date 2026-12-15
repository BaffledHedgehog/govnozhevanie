package dev.govnoshevanie2.mixin;

import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PalettedContainer.class)
public interface NexusPalettedContainerAccess<T> {
    @Accessor("strategy")
    Strategy<T> nexus$strategy();
}
