package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.*;
import net.minecraft.util.Brightness;
import net.minecraft.world.item.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Private nearby ray segments: world anchors, native depth/fog and no midpoint chunk ticket. */
final class WorldBeam implements AutoCloseable {
    private static final int SEGMENTS_PER_RADIUS = 16;
    private final ServerPlayer viewer;
    private final ElementHolder holder=new ElementHolder();
    private final Int2ObjectOpenHashMap<ItemDisplayElement> parts=new Int2ObjectOpenHashMap<>();
    private final ItemStack model;
    private float width = .34f;
    private int tint = -1;
    private int fadeColor = -1;
    private Vec3 lastStart,lastEnd,lastAnchor;
    private double segmentLength=64;
    WorldBeam(ServerPlayer viewer,boolean connected){
        this(viewer,Govnoshevanie2.id(connected?"laser_link_red":"laser_link_yellow"));
    }
    WorldBeam(ServerPlayer viewer,Identifier itemModel){
        this.viewer=viewer;model=new ItemStack(Content.MINER_LASER);
        model.set(DataComponents.ITEM_MODEL,itemModel);
        new ManualAttachment(holder,viewer.level(),viewer::position);holder.startWatching(viewer);
    }
    void style(float width,int rgb){
        if(this.width==width&&tint==rgb)return;
        this.width=width;tint=rgb;
        model.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(java.util.List.of(),java.util.List.of(),java.util.List.of(),java.util.List.of(rgb)));
        for(var part:parts.values())part.setItem(model.copy());
        lastStart=null;
    }
    /** The private orange material fades on the client between server ticks. */
    void startFade(long gameTime) {
        fadeColor = 0xFD0000 | Math.floorMod(gameTime, 24000);
        for (var part : parts.values()) {
            part.setGlowing(true);
            part.setGlowColorOverride(fadeColor);
        }
    }
    void update(Vec3 start,Vec3 end){
        // Polymer can detach an observer during a client-world reset. Reattach
        // existing segments once the new world is ready; this is a no-op normally.
        if(!viewer.connection.hasClientLoaded()){holder.stopWatching(viewer);return;}
        holder.startWatching(viewer);
        Vec3 anchor=viewerSectionAnchor(viewer);
        boolean changed=!start.equals(lastStart)||!end.equals(lastEnd)||!anchor.equals(lastAnchor);
        double length=start.distanceTo(end);
        if(length<.001){clear();return;}
        Vec3 unit=end.subtract(start).scale(1/length),relative=viewer.getEyePosition().subtract(start);
        double projection=relative.dot(unit),nearest=Math.clamp(projection,0,length);
        double radius=visibleRadius(viewer);
        double desiredSegmentLength=Math.max(64,radius/SEGMENTS_PER_RADIUS);
        if(segmentLength!=desiredSegmentLength){
            clear();segmentLength=desiredSegmentLength;changed=true;
        }
        double perpendicular=relative.lengthSqr()-projection*projection;
        if(viewer.getEyePosition().distanceToSqr(start.add(unit.scale(nearest)))>radius*radius){clear();return;}
        double half=Math.sqrt(Math.max(0,radius*radius-perpendicular));
        int first=(int)Math.floor(Math.max(0,projection-half)/segmentLength),last=(int)Math.floor(Math.min(length,projection+half)/segmentLength);
        for(var iterator=parts.int2ObjectEntrySet().iterator();iterator.hasNext();){var entry=iterator.next();if(entry.getIntKey()<first||entry.getIntKey()>last){holder.removeElement(entry.getValue());iterator.remove();}}
        Quaternionf rotation=null;
        for(int i=first;i<=last;i++){
            double a=i*segmentLength,b=Math.min(length,(i+1)*segmentLength);if(b<=a)continue;
            var display=parts.get(i);
            double closest=Math.clamp(projection,a,b);
            // Keep a light ray rasterizable when its physical diameter falls
            // below a pixel. Otherwise diagonal/long beams undersample their
            // luminous core before bloom extraction. Each view is private.
            float renderWidth=Math.max(width,(float)viewer.getEyePosition().distanceTo(start.add(unit.scale(closest)))/20f);
            if(display!=null&&!changed&&Math.abs(display.getScale().x()-renderWidth)<Math.max(.001f,renderWidth*.02f))continue;
            boolean newlyCreated=display==null;
            if(rotation==null)rotation=new Quaternionf().rotationTo(0,0,1,(float)unit.x,(float)unit.y,(float)unit.z);
            if(newlyCreated){
                display=new ItemDisplayElement(model.copy());display.setItemDisplayContext(ItemDisplayContext.NONE);
                display.setBrightness(Brightness.FULL_BRIGHT);display.setShadowRadius(0);display.setShadowStrength(0);
                display.setDisplaySize(0,0); // Native zero dimensions disable entity frustum culling.
                display.setViewRange(Math.max(8,(float)radius/64+1));
                display.setTeleportDuration(1);display.setInterpolationDuration(1);
                if (fadeColor != -1) { display.setGlowing(true);display.setGlowColorOverride(fadeColor); }
                parts.put(i,display);
            }
            Vec3 center=start.add(unit.scale((a+b)/2));
            display.setOverridePos(anchor);
            display.setTranslation(center.subtract(anchor).toVector3f());
            display.setLeftRotation(rotation);display.setScale(new Vector3f(renderWidth,renderWidth,(float)(b-a)));display.startInterpolation();
            if(newlyCreated)holder.addElement(display);
        }
        lastStart=start;lastEnd=end;lastAnchor=anchor;
        holder.tick();
    }
    private static Vec3 viewerSectionAnchor(ServerPlayer viewer){
        var pos=viewer.blockPosition();
        int x=Math.floorDiv(pos.getX(),16)*16+8;
        int y=Math.floorDiv(pos.getY(),16)*16+8;
        int z=Math.floorDiv(pos.getZ(),16)*16+8;
        return new Vec3(x,y,z);
    }
    static boolean inRange(ServerPlayer player,Vec3 start,Vec3 end){
        var delta=end.subtract(start);double length=delta.lengthSqr();
        double t=length==0?0:Math.clamp(player.getEyePosition().subtract(start).dot(delta)/length,0,1);
        double radius=visibleRadius(player);
        return player.getEyePosition().distanceToSqr(start.add(delta.scale(t)))<=radius*radius;
    }
    private static double visibleRadius(ServerPlayer player){
        int view=player.getChunkTrackingView() instanceof ChunkTrackingView.Positioned p?p.viewDistance():player.requestedViewDistance();
        // Native 26.3 Camera uses max(renderDistance * 4, cloudRange * 16),
        // with cloudRange up to 128 chunks. Cover that far plane and wide-FoV
        // corners; adaptive segments bound displays even for very long links.
        double farPlane=Math.max(2048,Math.max(view,player.requestedViewDistance())*64.0);
        return farPlane*4;
    }
    private void clear(){for(var display:parts.values())holder.removeElement(display);parts.clear();holder.tick();}
    @Override public void close(){holder.destroy();}
}
