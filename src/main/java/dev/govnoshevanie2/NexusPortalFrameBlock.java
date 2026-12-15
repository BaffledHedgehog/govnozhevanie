package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.virtualentity.api.*;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Native frame collision/redstone with a separate inserted-key visual. */
public final class NexusPortalFrameBlock extends EndPortalFrameBlock implements PolymerBlock,BlockWithElementHolder {
    public NexusPortalFrameBlock(Properties p){super(p);}
    @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,net.minecraft.world.level.BlockGetter level,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){
        // The inserted key is decorative; keep collision identical to the vanilla client carrier.
        return Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(HAS_EYE,false).getShape(level,pos,context);
    }
    @Override public BlockState getPolymerBlockState(BlockState state,PacketContext context){
        return Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(FACING,state.getValue(FACING)).setValue(HAS_EYE,false);
    }
    @Override public ElementHolder createElementHolder(ServerLevel level,BlockPos pos,BlockState state){
        return new KeyHolder(state);
    }
    private static final class KeyHolder extends ElementHolder {
        final ItemDisplayElement display=new ItemDisplayElement();
        KeyHolder(BlockState state){
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setTranslation(new org.joml.Vector3f(0,13/16f,0));
            update(state);addElement(display);
        }
        private void update(BlockState state){display.setItem(state.getValue(HAS_EYE)?new ItemStack(Content.NEXUS_KEY_INSERTED):ItemStack.EMPTY);}
        @Override public void notifyUpdate(eu.pb4.polymer.virtualentity.api.attachment.HolderAttachment.UpdateType type){
            super.notifyUpdate(type);
            if(type==eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.BLOCK_STATE_UPDATE&&getAttachment() instanceof eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment a)update(a.getBlockState());
        }
    }
    @Override public boolean tickElementHolder(ServerLevel level,BlockPos pos,BlockState state){return false;}
    @Override public Vec3 getElementHolderOffset(ServerLevel level,BlockPos pos,BlockState state){return Vec3.ZERO;}
}
