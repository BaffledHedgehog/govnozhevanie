package dev.govnoshevanie2;

import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Slow variant of the native unloading item frame. */
public final class SlowUnloadingFrameItem extends UnloadingFrameItem {
    public SlowUnloadingFrameItem(Properties properties) {
        super(properties);
    }

    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context,
                                                    HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("slow_unloading_frame");
    }
}
