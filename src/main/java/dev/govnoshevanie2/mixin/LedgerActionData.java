package dev.govnoshevanie2.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets="com.github.quiltservertools.ledger.actions.AbstractActionType",remap=false)
public interface LedgerActionData {
    @Accessor(value="extraData",remap=false) String govnoshevanie2$getExtraData();
    @Accessor(value="extraData",remap=false) void govnoshevanie2$setExtraData(String extraData);
    @Accessor(value="world",remap=false) Identifier govnoshevanie2$getWorld();
    @Accessor(value="pos",remap=false) BlockPos govnoshevanie2$getPos();
}
