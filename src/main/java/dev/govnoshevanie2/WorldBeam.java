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
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** Private nearby ray segments: world anchors, native depth/fog and no midpoint chunk ticket. */
final class WorldBeam implements AutoCloseable {
    private static final int SEGMENTS_PER_RADIUS = 16;
    private final ServerPlayer viewer;
    private final ElementHolder holder=new ElementHolder();
    private final Int2ObjectOpenHashMap<ItemDisplayElement> parts=new Int2ObjectOpenHashMap<>();
    private final java.util.ArrayList<RetiredPart> retiring=new java.util.ArrayList<>();
    private record RetiredPart(ItemDisplayElement display,long until) {}
    private final ItemStack model;
    private final boolean shaderTaper;
    private final boolean absorption;
    private final int beamType;
    private final float widthFactor;
    private float width = .34f;
    private int tint = -1;
    private int fadeColor = -1;
    private Vec3 lastStart,lastEnd,lastAnchor,lastEye;
    private double segmentLength=64;
    WorldBeam(ServerPlayer viewer,boolean connected){
        this(viewer,Govnoshevanie2.id(connected?"laser_link_red":"laser_link_yellow"));
    }
    WorldBeam(ServerPlayer viewer,Identifier itemModel){
        this.viewer=viewer;model=new ItemStack(Content.MINER_LASER);
        absorption=itemModel.getPath().equals("explosion_laser");
        String path=itemModel.getPath();
        beamType=path.equals("dimensional_sensor_laser")?248:path.equals("miner_laser")?250:path.equals("laser_link_yellow")?249:
                path.equals("linked_barrel_laser")?252:path.equals("phantom_miner_laser")?253:251;
        widthFactor=path.equals("linked_barrel_laser")?.25f:1f;
        shaderTaper=absorption||itemModel.getPath().equals("laser_link_red")
                ||itemModel.getPath().equals("laser_link_yellow")||itemModel.getPath().equals("miner_laser")
                ||itemModel.getPath().equals("dimensional_sensor_laser")||itemModel.getPath().equals("linked_barrel_laser")||itemModel.getPath().equals("phantom_miner_laser");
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
        for(var iterator=retiring.iterator();iterator.hasNext();) {
            var old=iterator.next();
            if(viewer.level().getGameTime()>=old.until()){holder.removeElement(old.display());iterator.remove();}
        }
        // Polymer can detach an observer during a client-world reset. Reattach
        // existing segments once the new world is ready; this is a no-op normally.
        if(!viewer.connection.hasClientLoaded()){holder.stopWatching(viewer);return;}
        holder.startWatching(viewer);
        Vec3 anchor=viewerSectionAnchor(viewer);
        if(beamType==248&&lastAnchor!=null) {
            int view=viewer.getChunkTrackingView() instanceof ChunkTrackingView.Positioned p?p.viewDistance():viewer.requestedViewDistance();
            double margin=Math.clamp((view-1)*16.0,8,64);
            if(Math.abs(viewer.getX()-lastAnchor.x)<=margin&&Math.abs(viewer.getZ()-lastAnchor.z)<=margin
                    &&Math.abs(viewer.getY()-lastAnchor.y)<=64)anchor=lastAnchor;
        }
        Vec3 eye=viewer.getEyePosition();
        boolean changed=!start.equals(lastStart)||!end.equals(lastEnd)||!anchor.equals(lastAnchor)||!eye.equals(lastEye);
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
        int parameterRed=parameterRed();
        for(int i=first;i<=last;i++){
            double a=i*segmentLength,b=Math.min(length,(i+1)*segmentLength);if(b<=a)continue;
            var display=parts.get(i);
            if(beamType==248&&display!=null&&!anchor.equals(display.getOverridePos())) {
                // Native display metadata is rebuilt on an entity tick, while
                // position packets can apply between ticks. Never rebase an
                // existing sensor display: create a fully initialized proxy
                // and retain its identical predecessor through initial ticks.
                retiring.add(new RetiredPart(display,viewer.level().getGameTime()+4));
                parts.remove(i);display=null;
            }
            // Quantize absolute endpoint widths, rather than one width per segment.
            // Both sides of every joint therefore reconstruct the same width.
            int widthA=widthCode(Math.max(width*widthFactor,eye.distanceTo(start.add(unit.scale(a)))*.035*widthFactor));
            int widthB=widthCode(Math.max(width*widthFactor,eye.distanceTo(start.add(unit.scale(b)))*.035*widthFactor));
            if (beamType == 251 || beamType == 249) {
                // Keep a conservative raster proxy, but encode the physical
                // diameter separately so links shrink naturally in perspective.
                widthB = Math.max(widthA, widthB);
                widthA = widthCode(width * widthFactor);
            }
            float renderWidth=shaderTaper?widthFromCode(Math.max(widthA,widthB)):width;
            // Keep a rasterizable proxy for subpixel barrel links. Their actual
            // quarter-width profile is applied in the fragment shader.
            if (beamType == 252) renderWidth /= widthFactor;
            if(display!=null&&!changed&&Math.abs(display.getScale().x()-renderWidth)<Math.max(.001f,renderWidth*.02f))continue;
            boolean newlyCreated=display==null;
            if(rotation==null){
                Vec3 towardEye=eye.subtract(start.add(unit.scale(nearest)));
                Vec3 across=towardEye.cross(unit);
                if(across.lengthSqr()<1e-10)across=(Math.abs(unit.y)<.9?new Vec3(0,1,0):new Vec3(1,0,0)).cross(unit);
                across=across.normalize();Vec3 normal=unit.cross(across).normalize();
                rotation=new Quaternionf().setFromNormalized(new Matrix3f().setColumn(0,across.toVector3f())
                        .setColumn(1,normal.toVector3f()).setColumn(2,unit.toVector3f()));
            }
            if(newlyCreated){
                display=new ItemDisplayElement(model.copy());display.setItemDisplayContext(ItemDisplayContext.NONE);
                display.setBrightness(Brightness.FULL_BRIGHT);display.setShadowRadius(0);display.setShadowStrength(0);
                display.setDisplaySize(0,0); // Native zero dimensions disable entity frustum culling.
                display.setViewRange(Math.max(8,(float)radius/64+1));
                // Sensor endpoints are fixed. Its per-tick camera proxy updates
                // must not interpolate the anchor and its inverse translation
                // on independent native clocks when crossing a section border.
                display.setTeleportDuration(beamType==248?0:1);
                display.setInterpolationDuration(beamType==248?0:1);
                if (fadeColor != -1) { display.setGlowing(true);display.setGlowColorOverride(fadeColor); }
                parts.put(i,display);
            }
            if(shaderTaper){
                int encoded=parameterRed<<16|widthA<<8|widthB;
                var previous=display.getItem().get(DataComponents.CUSTOM_MODEL_DATA);
                if(previous==null||previous.colors().isEmpty()||previous.colors().getFirst()!=encoded){
                    var item=model.copy();item.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(
                            java.util.List.of(),java.util.List.of(),java.util.List.of(),java.util.List.of(encoded)));
                display.setItem(item);
                }
            }
            Vec3 center=start.add(unit.scale((a+b)/2));
            display.setOverridePos(anchor);
            display.setTranslation(center.subtract(anchor).toVector3f());
            display.setLeftRotation(rotation);display.setScale(new Vector3f(renderWidth,renderWidth,(float)(b-a)));
            if(beamType!=248)display.startInterpolation();
            if(newlyCreated)holder.addElement(display);
        }
        lastStart=start;lastEnd=end;lastAnchor=anchor;lastEye=eye;
        holder.tick();
    }
    private static int widthCode(double width){return Math.clamp((int)Math.round(Math.log(width)/Math.log(2)*16+64),0,255);}
    private static float widthFromCode(int code){return (float)Math.pow(2,(code-64)/16.0);}
    private int parameterRed(){
        if(!absorption)return beamType;
        int best=0;double error=Double.MAX_VALUE;
        for(int stage=0;stage<20;stage++){
            double t=stage/19.0,r=27+228*t,g=62+76*t,b=104-72*t;
            double delta=Math.pow((tint>>16&255)-r,2)+Math.pow((tint>>8&255)-g,2)+Math.pow((tint&255)-b,2);
            if(delta<error){error=delta;best=stage;}
        }
        return 160+best;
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
    private void clear(){for(var display:parts.values())holder.removeElement(display);parts.clear();for(var old:retiring)holder.removeElement(old.display());retiring.clear();holder.tick();}
    @Override public void close(){holder.destroy();}
}
