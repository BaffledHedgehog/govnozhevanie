package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemFrameItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Keeps vanilla frame placement/prediction and registers its persistent variant during item registration. */
public class UnloadingFrameItem extends ItemFrameItem implements PolymerItem {
    static final AttachmentType<Long> NEXT_WORK = AttachmentRegistry.create(
            Govnoshevanie2.id("unloading_frame_next_work"), builder -> builder.persistent(Codec.LONG));
    static final AttachmentType<Boolean> SLOW_MODE = AttachmentRegistry.create(
            Govnoshevanie2.id("unloading_frame_slow_mode"), builder -> builder.persistent(Codec.BOOL));

    public UnloadingFrameItem(Properties properties) {
        super(EntityTypes.ITEM_FRAME, properties);
    }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) {
        return Items.ITEM_FRAME;
    }

    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("unloading_frame");
    }
}
