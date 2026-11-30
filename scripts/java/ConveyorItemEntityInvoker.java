package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Test-only access to vanilla's native merge predicate, including the production resident guard. */
@Mixin(ItemEntity.class)
public interface ConveyorItemEntityInvoker {
    @Invoker("tryToMerge")
    void gv2$invokeTryToMerge(ItemEntity other);
}
