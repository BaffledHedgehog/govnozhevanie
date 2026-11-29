package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.*;

/** A frozen directional pulse, bounded by loaded sections; projections belong only to its owner. */
public final class Resonance {
    static final TagKey<Block> METALS=TagKey.create(Registries.BLOCK,Govnoshevanie2.id("resonator_metals"));
    private static final double COS2=Math.pow(Math.cos(Math.toRadians(10)),2),TAN=Math.tan(Math.toRadians(10));
    private static final IdentityHashMap<ServerPlayer,Session> ACTIVE=new IdentityHashMap<>();
    private Resonance(){}
    public static void initialize(){
        UseBlockCallback.EVENT.register((player,level,hand,hit)->player.getItemInHand(hand).is(Content.RESONATOR)?use(player,hand):InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player,level,hand,entity,hit)->player.getItemInHand(hand).is(Content.RESONATOR)?use(player,hand):InteractionResult.PASS);
        ServerTickEvents.END_SERVER_TICK.register(server->{
            var iterator=ACTIVE.entrySet().iterator();
            while(iterator.hasNext()){var entry=iterator.next();if(entry.getValue().tick()){entry.getValue().close();iterator.remove();}}
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->server.execute(()->{var session=ACTIVE.remove(handler.player);if(session!=null)session.close();}));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server->{ACTIVE.values().forEach(Session::close);ACTIVE.clear();});
    }
    static InteractionResult use(Player player,InteractionHand hand){
        if(!(player instanceof ServerPlayer p))return InteractionResult.SUCCESS;
        var stack=p.getItemInHand(hand);
        if(p.getCooldowns().isOnCooldown(stack))return InteractionResult.SUCCESS;
        p.getCooldowns().addCooldown(stack,100);
        var previous=ACTIVE.put(p,new Session(p));if(previous!=null)previous.close();
        stack.hurtAndBreak(1,p,hand==InteractionHand.MAIN_HAND?net.minecraft.world.entity.EquipmentSlot.MAINHAND:net.minecraft.world.entity.EquipmentSlot.OFFHAND);
        p.level().playSound(null,p.getX(),p.getY(),p.getZ(),Content.RESONATOR_USE,net.minecraft.sounds.SoundSource.PLAYERS,1,1);
        return InteractionResult.SUCCESS;
    }
    private record Mask(ItemDisplayElement display,int strength,int layer){}
    private static final class Session {
        final ServerPlayer player;final net.minecraft.server.level.ServerLevel level;
        final Vec3 eye,look;final ElementHolder holder=new ElementHolder();final ArrayList<Mask> masks=new ArrayList<>();
        int age;
        Session(ServerPlayer player){this.player=player;level=player.level();eye=player.getEyePosition();look=player.getLookAngle();new ManualAttachment(holder,level,()->eye);holder.startWatching(player);}
        boolean tick(){
            if(player.isRemoved()||!player.isAlive()||player.level()!=level||age>=100)return true;
            if(age<20)addSlice(age*10,(age+1)*10);
            for(var mask:masks){
                double in=smoothstep((age-mask.layer)/5.0);
                // Even the furthest layer finishes fading before the next allowed pulse.
                double out=1-smoothstep((age-(70+mask.layer))/10.0);
                int value=(int)Math.round(mask.strength*in*out);
                mask.display.setGlowColorOverride(value*0x010101);
            }
            holder.tick();age++;return false;
        }
        void addSlice(int from,int to){
            var a=eye.add(look.scale(from));var b=eye.add(look.scale(to));
            double radius=to*TAN+1;var box=new AABB(a,b).inflate(radius);
            var selected=new LongOpenHashSet();var pos=new BlockPos.MutableBlockPos();
            for(int cx=((int)Math.floor(box.minX))>>4;cx<=((int)Math.floor(box.maxX))>>4;cx++)
                for(int cz=((int)Math.floor(box.minZ))>>4;cz<=((int)Math.floor(box.maxZ))>>4;cz++){
                    var chunk=level.getChunkSource().getChunkNow(cx,cz);if(chunk==null)continue;
                    int minX=Math.max(cx*16,(int)Math.floor(box.minX)),maxX=Math.min(cx*16+15,(int)Math.floor(box.maxX));
                    int minZ=Math.max(cz*16,(int)Math.floor(box.minZ)),maxZ=Math.min(cz*16+15,(int)Math.floor(box.maxZ));
                    int minY=Math.max(level.getMinY(),(int)Math.floor(box.minY)),maxY=Math.min(level.getMaxY()-1,(int)Math.floor(box.maxY));
                    for(int sy=minY>>4;sy<=maxY>>4;sy++){
                        double dx=cx*16+8-eye.x,dy=sy*16+8-eye.y,dz=cz*16+8-eye.z;
                        double projection=dx*look.x+dy*look.y+dz*look.z;
                        if(projection+14<from||projection-14>to)continue;
                        var section=chunk.getSections()[chunk.getSectionIndex(sy*16)];
                        if(!section.maybeHas(state->state.is(METALS)))continue;
                        for(int y=Math.max(minY,sy*16);y<=Math.min(maxY,sy*16+15);y++)for(int z=minZ;z<=maxZ;z++)for(int x=minX;x<=maxX;x++){
                            double vx=x+.5-eye.x,vy=y+.5-eye.y,vz=z+.5-eye.z;
                            double depth=vx*look.x+vy*look.y+vz*look.z;
                            if(depth<from||depth>=to||depth*depth<COS2*(vx*vx+vy*vy+vz*vz))continue;
                            if(section.getBlockState(x&15,y&15,z&15).is(METALS)&&level.getWorldBorder().isWithinBounds(pos.set(x,y,z)))selected.add(pos.asLong());
                        }
                    }
                }
            // Coalesce exact X runs; no highlight spills into adjacent non-metal blocks.
            for(long packed:selected){
                var at=BlockPos.of(packed);if(selected.contains(at.west().asLong()))continue;
                int length=1;while(selected.contains(at.offset(length,0,0).asLong()))length++;
                int strength=(int)(255*(.3+.7*(1-(from+to)/400.0)));
                var display=ScopeOres.createMarker(packed,length,8);
                var stack=display.getItem().copy();stack.set(DataComponents.ITEM_MODEL,Govnoshevanie2.id("resonator_marker"));
                stack.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(List.of(),List.of(),List.of(),List.of(0xFFFFFF)));
                display.setItem(stack);display.setGlowColorOverride(0);
                holder.addElement(display);masks.add(new Mask(display,strength,from/10));
            }
        }
        private static double smoothstep(double t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
        void close(){holder.destroy();}
    }
}
