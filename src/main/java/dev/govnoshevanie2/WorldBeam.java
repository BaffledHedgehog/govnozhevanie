package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.*;
import net.minecraft.util.Brightness;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Private nearby ray segments: world anchors, native depth/fog and no midpoint chunk ticket. */
final class WorldBeam implements AutoCloseable {
    private final ServerPlayer viewer;
    private final ElementHolder holder=new ElementHolder();
    private final Int2ObjectOpenHashMap<ItemDisplayElement> parts=new Int2ObjectOpenHashMap<>();
    private final ItemStack model;
    private Vec3 lastStart,lastEnd;
    WorldBeam(ServerPlayer viewer,boolean connected){
        this.viewer=viewer;model=new ItemStack(Content.MINER_LASER);
        model.set(DataComponents.ITEM_MODEL,Govnoshevanie2.id(connected?"laser_link_green":"laser_link_yellow"));
        new ManualAttachment(holder,viewer.level(),viewer::position);holder.startWatching(viewer);
    }
    void update(Vec3 start,Vec3 end){
        boolean changed=!start.equals(lastStart)||!end.equals(lastEnd);
        double length=start.distanceTo(end);
        if(length<.001){clear();return;}
        Vec3 unit=end.subtract(start).scale(1/length),relative=viewer.getEyePosition().subtract(start);
        double projection=relative.dot(unit),nearest=Math.clamp(projection,0,length);
        int view=viewer.getChunkTrackingView() instanceof ChunkTrackingView.Positioned p?p.viewDistance():viewer.requestedViewDistance();
        double radius=(view+2)*16.0;
        double perpendicular=relative.lengthSqr()-projection*projection;
        if(viewer.getEyePosition().distanceToSqr(start.add(unit.scale(nearest)))>radius*radius){clear();return;}
        double half=Math.sqrt(Math.max(0,radius*radius-perpendicular));
        int first=(int)Math.floor(Math.max(0,projection-half)/16),last=(int)Math.floor(Math.min(length,projection+half)/16);
        for(var iterator=parts.int2ObjectEntrySet().iterator();iterator.hasNext();){var entry=iterator.next();if(entry.getIntKey()<first||entry.getIntKey()>last){holder.removeElement(entry.getValue());iterator.remove();}}
        var rotation=new Quaternionf().rotationTo(0,0,1,(float)unit.x,(float)unit.y,(float)unit.z);
        for(int i=first;i<=last;i++){
            double a=i*16.0,b=Math.min(length,(i+1)*16.0);if(b<=a)continue;
            var display=parts.get(i);
            if(display!=null&&!changed)continue;
            if(display==null){
                display=new ItemDisplayElement(model);display.setItemDisplayContext(ItemDisplayContext.NONE);
                display.setBrightness(Brightness.FULL_BRIGHT);display.setShadowRadius(0);display.setShadowStrength(0);
                display.setDisplaySize(0,0);display.setViewRange(Math.max(8,(float)radius/64+1));
                display.setTeleportDuration(1);display.setInterpolationDuration(1);
                parts.put(i,display);holder.addElement(display);
            }
            display.setOverridePos(start.add(unit.scale((a+b)/2)));
            display.setLeftRotation(rotation);display.setScale(new Vector3f(.4f,.4f,(float)(b-a)));display.startInterpolation();
        }
        lastStart=start;lastEnd=end;
        holder.tick();
    }
    static boolean inRange(ServerPlayer player,Vec3 start,Vec3 end){
        var delta=end.subtract(start);double length=delta.lengthSqr();
        double t=length==0?0:Math.clamp(player.getEyePosition().subtract(start).dot(delta)/length,0,1);
        int view=player.getChunkTrackingView() instanceof ChunkTrackingView.Positioned p?p.viewDistance():player.requestedViewDistance();
        return player.getEyePosition().distanceToSqr(start.add(delta.scale(t)))<=Math.pow((view+2)*16.0,2);
    }
    private void clear(){for(var display:parts.values())holder.removeElement(display);parts.clear();holder.tick();}
    @Override public void close(){holder.destroy();}
}
