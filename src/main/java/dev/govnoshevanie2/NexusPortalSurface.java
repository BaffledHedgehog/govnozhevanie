package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment;
import eu.pb4.polymer.virtualentity.api.attachment.HolderAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** One chunk-bound material plane with viewer winding updates for an entire active 3x3 aperture. */
final class NexusPortalSurface extends ElementHolder {
    private final ItemDisplayElement display;
    private final java.util.Map<java.util.UUID,Integer> colors=new java.util.HashMap<>();
    private int revision;
    private NexusPortalSurface(){
        display=new ItemDisplayElement(new ItemStack(Content.NEXUS_PORTAL_SURFACE));
        display.setItemDisplayContext(ItemDisplayContext.NONE);display.setScale(new Vector3f(3,.01f,3));
        display.setBrightness(Brightness.FULL_BRIGHT);display.setShadowRadius(0);display.setShadowStrength(0);
        display.setDisplaySize(4,4);display.setViewRange(4);addElement(display);
    }
    static void show(ServerLevel level,BlockPos center){
        var chunk=level.getChunkSource().getChunkNow(center.getX()>>4,center.getZ()>>4);if(chunk==null)return;
        var existing=BlockBoundAttachment.get(chunk,center);
        if(existing!=null&&!existing.isRemoved()&&existing.holder().getAttachment()==existing)return;
        new BlockBoundAttachment(new NexusPortalSurface(),chunk,chunk.getBlockState(center),center.immutable(),
                new Vec3(center.getX()+.5,center.getY()+.751,center.getZ()+.5),true);
    }
    @Override protected void onTick(){
        if(getWatchingPlayers().isEmpty()){colors.clear();return;}
        boolean changed=false;
        var online=new java.util.HashSet<java.util.UUID>();
        for(var connection:getWatchingPlayers()){
            var id=connection.player.getUUID();online.add(id);
            int color=NexusPortalView.color(id);
            if(!java.util.Objects.equals(colors.put(id,color),color))changed=true;
        }
        colors.keySet().retainAll(online);
        if(changed){
            var item=display.getItem().copy();
            item.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA,
                    new net.minecraft.world.item.component.CustomModelData(java.util.List.of((float)(++revision&1023)),java.util.List.of(),java.util.List.of(),java.util.List.of()));
            display.setItem(item);
        }
    }
    @Override public void notifyUpdate(HolderAttachment.UpdateType type){
        super.notifyUpdate(type);
        if(type==BlockBoundAttachment.BLOCK_STATE_UPDATE&&getAttachment() instanceof BlockBoundAttachment block
                &&!block.getBlockState().is(Blocks.END_PORTAL))destroy();
    }
}
