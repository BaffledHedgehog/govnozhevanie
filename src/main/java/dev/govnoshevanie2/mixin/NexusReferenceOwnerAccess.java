package dev.govnoshevanie2.mixin;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Holder.Reference.class)
public interface NexusReferenceOwnerAccess<T> {
    @Mutable
    @Accessor("owner")
    void nexus$setOwner(HolderOwner<T> owner);
}
