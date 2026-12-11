package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemEntity.class)
public interface OrbExpiryProbeAccess {
    @Accessor("age") void gv2$setAge(int age);
}
