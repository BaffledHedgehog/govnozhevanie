package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

public final class HopperEnhancerItem extends SimplePolymerItem {
    static final AttachmentType<Boolean> ENHANCED = AttachmentRegistry.createPersistent(Govnoshevanie2.id("hopper_enhanced"), Codec.BOOL);
    static final Identifier PLACED_MODEL = Govnoshevanie2.id("hopper_enhancer_placed");
    public HopperEnhancerItem(Properties properties) { super(properties, Items.AMETHYST_SHARD, true); }

    @Override public InteractionResult useOn(UseOnContext context) {
        if (context.getClickedFace() != Direction.UP) return InteractionResult.PASS;
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (!level.hasChunkAt(context.getClickedPos())) return InteractionResult.FAIL;
        if (context.getPlayer() != null && !context.getPlayer().mayUseItemAt(
                context.getClickedPos(), Direction.UP, context.getItemInHand())) return InteractionResult.FAIL;
        if (!(level.getBlockEntity(context.getClickedPos()) instanceof HopperBlockEntity hopper)) return InteractionResult.PASS;
        if (HopperEnhancers.enhanced(hopper)) return InteractionResult.CONSUME;
        HopperEnhancers.install(hopper);
        if (context.getPlayer() == null || !context.getPlayer().hasInfiniteMaterials()) context.getItemInHand().shrink(1);
        level.playSound(null, context.getClickedPos(), SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 1, 1);
        level.gameEvent(context.getPlayer(),net.minecraft.world.level.gameevent.GameEvent.BLOCK_CHANGE,context.getClickedPos());
        return InteractionResult.SUCCESS;
    }

    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return stack.getOrDefault(DataComponents.ITEM_MODEL, Govnoshevanie2.id("hopper_enhancer"));
    }
}
