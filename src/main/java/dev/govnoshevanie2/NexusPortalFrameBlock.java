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
    /** Reconcile late worldgen writes after FULL integration; never load another chunk. */
    static void reconcile(ServerLevel level,net.minecraft.world.level.chunk.LevelChunk chunk){
        var sections=chunk.getSections();var base=chunk.getPos();var pos=new BlockPos.MutableBlockPos();
        for(int s=0;s<sections.length;s++){
            var section=sections[s];if(!section.maybeHas(state->state.is(Content.NEXUS_PORTAL_FRAME)))continue;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                var state=section.getBlockState(x,y,z);if(!state.is(Content.NEXUS_PORTAL_FRAME))continue;
                pos.set(base.getMinBlockX()+x,chunk.getMinY()+s*16+y,base.getMinBlockZ()+z);
                var bound=eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.get(chunk,pos);
                if(bound==null||bound.isRemoved()||bound.holder().getAttachment()!=bound)
                    eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.of(new KeyHolder(state),level,chunk,pos.immutable(),state);
                else if(bound.getBlockState()!=state)bound.setBlockState(state);
            }
        }
    }
    private static final class KeyHolder extends ElementHolder {
        final ItemDisplayElement display=new ItemDisplayElement();
        KeyHolder(BlockState state){
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setBrightness(net.minecraft.util.Brightness.FULL_BRIGHT);
            display.setShadowRadius(0);display.setShadowStrength(0);
            display.setTranslation(new org.joml.Vector3f(0,13/16f,0));
            update(state);addElement(display);
        }
        private void update(BlockState state){display.setItem(state.getValue(HAS_EYE)?new ItemStack(Content.NEXUS_KEY_INSERTED):ItemStack.EMPTY);}
        @Override public void notifyUpdate(eu.pb4.polymer.virtualentity.api.attachment.HolderAttachment.UpdateType type){
            super.notifyUpdate(type);
            if(type==eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.BLOCK_STATE_UPDATE&&getAttachment() instanceof eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment a){
                update(a.getBlockState());
                // Existing empty Nexus frames already have a non-ticking holder.
                // Flush its changed item now, rather than waiting for a future chunk reload.
                display.tick();
            }
        }
    }
    @Override public boolean tickElementHolder(ServerLevel level,BlockPos pos,BlockState state){return false;}
    @Override public Vec3 getElementHolderOffset(ServerLevel level,BlockPos pos,BlockState state){return Vec3.ZERO;}
}
