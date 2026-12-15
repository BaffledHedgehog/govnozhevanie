package dev.govnoshevanie2.mixin;

import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(HolderSet.Named.class)
public interface NexusNamedOwnerAccess<T> {
    @Mutable
    @Accessor("owner")
    void nexus$setOwner(HolderOwner<T> owner);
}
