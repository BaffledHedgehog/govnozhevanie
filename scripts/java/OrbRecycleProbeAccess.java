package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ItemEntity.class)
public interface OrbRecycleProbeAccess {
    @Invoker("tryToMerge") void gv2$tryMerge(ItemEntity other);
}
