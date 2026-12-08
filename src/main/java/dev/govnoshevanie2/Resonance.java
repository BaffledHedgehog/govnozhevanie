package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.*;

/** A frozen directional pulse, bounded by loaded sections; projections belong only to its owner. */
public final class Resonance {
    static final TagKey<Block> METALS=TagKey.create(Registries.BLOCK,Govnoshevanie2.id("resonator_metals"));
    private static final IdentityHashMap<ServerPlayer,Session> ACTIVE=new IdentityHashMap<>();
    private Resonance(){}
    public static void initialize(){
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
        var settings=settings(p,stack);
        p.getCooldowns().addCooldown(stack,settings.cooldownTicks());
        var previous=ACTIVE.put(p,new Session(p,settings));if(previous!=null)previous.close();
        stack.hurtAndBreak(1,p,hand==InteractionHand.MAIN_HAND?net.minecraft.world.entity.EquipmentSlot.MAINHAND:net.minecraft.world.entity.EquipmentSlot.OFFHAND);
        p.level().playSound(null,p.getX(),p.getY(),p.getZ(),Content.RESONATOR_USE,net.minecraft.sounds.SoundSource.PLAYERS,1,1);
        return InteractionResult.SUCCESS;
    }
    record Settings(int cooldownTicks,int glowExtraTicks,double coneDegrees){}
    static Settings settings(ServerPlayer player,ItemStack stack){
        var enchantments=player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        int efficiency=EnchantmentHelper.getItemEnchantmentLevel(enchantments.getOrThrow(Enchantments.EFFICIENCY),stack);
        int power=EnchantmentHelper.getItemEnchantmentLevel(enchantments.getOrThrow(Enchantments.POWER),stack);
        int sweeping=EnchantmentHelper.getItemEnchantmentLevel(enchantments.getOrThrow(Enchantments.SWEEPING_EDGE),stack);
        return new Settings(Math.max(1,(int)Math.ceil(100/(1+.1*efficiency))),
                (int)Math.min(Integer.MAX_VALUE-100,40L*power),Math.min(89,10+3.0*sweeping));
    }
    static boolean intersectsCone(double depth,double distanceSquared,double cosAngle,double sinAngle){
        if(depth<0)return false;
        double perpendicular=Math.sqrt(Math.max(0,distanceSquared-depth*depth));
        // A block is highlighted when its bounding sphere touches the cone,
        // while its center still assigns it to exactly one depth slice.
        return perpendicular*cosAngle-depth*sinAngle<=Math.sqrt(3.0)*.5;
    }
    private record Mask(ItemDisplayElement display,int strength,int layer){}
    private static final class Session {
        final ServerPlayer player;final net.minecraft.server.level.ServerLevel level;
        final int glowExtraTicks;final double cosAngle,sinAngle,tan;
        final Vec3 eye,look;final ElementHolder holder=new ElementHolder();final ArrayList<Mask> masks=new ArrayList<>();
        int age;
        Session(ServerPlayer player,Settings settings){this.player=player;level=player.level();eye=player.getEyePosition();look=player.getLookAngle();
            glowExtraTicks=settings.glowExtraTicks();double angle=Math.toRadians(settings.coneDegrees());cosAngle=Math.cos(angle);sinAngle=Math.sin(angle);tan=Math.tan(angle);
            new ManualAttachment(holder,level,()->eye);holder.startWatching(player);}
        boolean tick(){
            if(player.isRemoved()||!player.isAlive()||player.level()!=level||age>=100+glowExtraTicks)return true;
            if(age<20)addSlice(age*10,(age+1)*10);
            for(var mask:masks){
                double in=smoothstep((age-mask.layer)/5.0);
                double out=1-smoothstep((age-(70L+glowExtraTicks+mask.layer))/10.0);
                int value=(int)Math.round(mask.strength*in*out);
                mask.display.setGlowColorOverride(value*0x010101);
            }
            holder.tick();age++;return false;
        }
        void addSlice(int from,int to){
            var a=eye.add(look.scale(from));var b=eye.add(look.scale(to));
            // Even exceptionally high Sweeping levels stay within the loaded 200-block scan volume.
            double radius=Math.min(200,to*tan+Math.sqrt(3.0)*.5/cosAngle+.5);var box=new AABB(a,b).inflate(radius);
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
                            double distance2=vx*vx+vy*vy+vz*vz;
                            if(depth<from||depth>=to||distance2>200*200
                                    ||!intersectsCone(depth,distance2,cosAngle,sinAngle))continue;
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
