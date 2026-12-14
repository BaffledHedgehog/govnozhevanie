package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.*;
import org.joml.Vector3f;
import java.util.*;

/** Native held-mining input against one recipient-only, collision-free light-zero target. */
public final class PhantomMining {
    static final int MINE_TICKS=15;
    static int miningTicks(Kind kind) { return kind==Kind.SUN || kind==Kind.MOON || kind==Kind.BRAINS ? 60 : MINE_TICKS; }
    public enum Kind {
        NONE(0),SUN(1),MOON(2),AIR(3),END(4),DAY(5),NIGHT(6),BRAINS(7);
        final int id;Kind(int id){this.id=id;}
        Item item(){return switch(this){case SUN->Content.SUN_BLOCK_ITEM;case MOON->Content.MOON_BLOCK_ITEM;
            case AIR->Content.AIR_BLOCK_ITEM;case END->Content.END_SKY_BLOCK_ITEM;case DAY->Content.DAY_SKY_BLOCK_ITEM;
            case NIGHT->Content.NIGHT_SKY_BLOCK_ITEM;default->Items.AIR;};}
    }
    private static final Map<ServerPlayer,Session> PLAYERS=new IdentityHashMap<>();
    private static final Map<ServerLevel,SkyData> SKIES=new IdentityHashMap<>();
    private static final Map<ServerPlayer,Boolean> SOLAR_VIEWS=new IdentityHashMap<>();
    private static final class Session {
        final ServerLevel level;BlockPos proxy;Kind kind=Kind.NONE;long started,lastPunch,lastRefresh,lastPulseTick=Long.MIN_VALUE;
        boolean mining,pulseStarted;int punchStreak;
        int stage=-1;WorldEffect cracks;PhantomOutlineMask outline;eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement crackModel;
        ServerPlayer brainTarget;
        Session(ServerLevel level){this.level=level;}
    }
    private static final class SkyData extends SavedData {
        long sunPhase=Long.MIN_VALUE,moonPhase=Long.MIN_VALUE,sunUntil=Long.MIN_VALUE,moonUntil=Long.MIN_VALUE;
        private static final Codec<SkyData> CODEC=RecordCodecBuilder.create(i->i.group(
                Codec.LONG.optionalFieldOf("sun_phase",Long.MIN_VALUE).forGetter(d->d.sunPhase),
                Codec.LONG.optionalFieldOf("moon_phase",Long.MIN_VALUE).forGetter(d->d.moonPhase),
                Codec.LONG.optionalFieldOf("sun_until",Long.MIN_VALUE).forGetter(d->d.sunUntil),
                Codec.LONG.optionalFieldOf("moon_until",Long.MIN_VALUE).forGetter(d->d.moonUntil)
        ).apply(i,(sun,moon,sunUntil,moonUntil)->{var d=new SkyData();d.sunPhase=sun;d.moonPhase=moon;d.sunUntil=sunUntil;d.moonUntil=moonUntil;return d;}));
        static final SavedDataType<SkyData> TYPE=new SavedDataType<>(Govnoshevanie2.id("phantom_sky"),SkyData::new,CODEC,DataFixTypes.LEVEL);
    }
    private PhantomMining(){}
    public static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{
            for(var player:server.getPlayerList().getPlayers())tick(player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{clear(handler.player,false);SOLAR_VIEWS.remove(handler.player);});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var player:List.copyOf(PLAYERS.keySet()))clear(player,true);});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{PLAYERS.clear();SKIES.clear();SOLAR_VIEWS.clear();});
    }
    private static SkyData sky(ServerLevel level){return SKIES.computeIfAbsent(level,l->l.getDataStorage().computeIfAbsent(SkyData.TYPE));}
    private static long nextTime(long now,long offset){long target=Math.floorDiv(now,24000)*24000+offset;return target>now?target:target+24000;}
    private static SkyData activeSky(ServerLevel level){
        var data=sky(level);long now=level.getDefaultClockTime();boolean changed=false;
        if(data.sunPhase!=Long.MIN_VALUE){if(data.sunUntil==Long.MIN_VALUE)data.sunUntil=nextTime(data.sunPhase*12000,18000);data.sunPhase=Long.MIN_VALUE;changed=true;}
        if(data.moonPhase!=Long.MIN_VALUE){if(data.moonUntil==Long.MIN_VALUE)data.moonUntil=nextTime(data.moonPhase*12000,6000);data.moonPhase=Long.MIN_VALUE;changed=true;}
        if(data.sunUntil!=Long.MIN_VALUE && now>=data.sunUntil){data.sunUntil=Long.MIN_VALUE;changed=true;}
        if(data.moonUntil!=Long.MIN_VALUE && now>=data.moonUntil){data.moonUntil=Long.MIN_VALUE;changed=true;}
        if(changed)data.setDirty();return data;
    }
    public static boolean sunHidden(ServerLevel level){return level.dimension()==Level.OVERWORLD && activeSky(level).sunUntil!=Long.MIN_VALUE;}
    static boolean moonHidden(ServerLevel level){return level.dimension()==Level.OVERWORLD && activeSky(level).moonUntil!=Long.MIN_VALUE;}
    public static boolean solarNight(ServerLevel level){return level.dimension()==Level.OVERWORLD && Math.floorMod(level.getDefaultClockTime(),24000)<12000 && sunHidden(level);}
    static Vec3 celestialDirection(ServerPlayer player,boolean moon){
        double radians=Math.toRadians(player.level().environmentAttributes().getValue(moon?EnvironmentAttributes.MOON_ANGLE:EnvironmentAttributes.SUN_ANGLE,player.getEyePosition()));
        return new Vec3(-Math.sin(radians),Math.cos(radians),0);
    }
    private static boolean pointsAt(Vec3 look,Vec3 body,double halfSize){
        double forward=look.dot(body);if(body.y<=.0001 || forward<=0)return false;
        var vertical=new Vec3(body.y,-body.x,0);
        return Math.abs(look.z/forward)<=halfSize && Math.abs(look.dot(vertical)/forward)<=halfSize;
    }
    static Kind target(ServerPlayer player){
        var world=player.level();var eye=player.getEyePosition();var look=player.getLookAngle();
        var aim=Brains.aim(player);
        if(aim.player()!=null)return Kind.BRAINS;
        if(aim.blocked())return Kind.NONE;
        double length=LoadedRay.loadedDistance(world,eye,look,200);
        if(length<=0)return Kind.NONE;
        var hit=world.clip(new ClipContext(eye,eye.add(look.scale(length)),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        if(hit.getType()==HitResult.Type.BLOCK){
            double reach=player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE);
            return eye.distanceToSqr(hit.getLocation())>reach*reach?Kind.AIR:Kind.NONE;
        }
        if(world.dimension()==Level.OVERWORLD){
            if(!sunHidden(world)&&pointsAt(look,celestialDirection(player,false),.3))return Kind.SUN;
            if(!moonHidden(world)&&pointsAt(look,celestialDirection(player,true),.2))return Kind.MOON;
            if(look.y>0)return !solarNight(world)&&Math.floorMod(world.getDefaultClockTime(),24000)<12000?Kind.DAY:Kind.NIGHT;
        }else if(world.dimension()==Level.END && look.y>0)return Kind.END;
        return Kind.AIR;
    }
    public static void punch(ServerPlayer player){
        if(!player.getMainHandItem().is(Content.PHANTOM_PICKAXE) || player.isSpectator() || !player.getAbilities().mayBuild)return;
        var state=PLAYERS.computeIfAbsent(player,p->new Session(p.level()));
        if(state.level!=player.level()){clear(player,false);return;}
        long now=player.level().getGameTime();
        state.lastPunch=now;
        if(state.lastPulseTick!=now){
            long gap=now-state.lastPulseTick;
            boolean headPulse=Brains.aim(player).player()!=null && gap>=1 && gap<=7;
            state.punchStreak=state.lastPulseTick==now-1 || headPulse?Math.min(3,state.punchStreak+1):1;
            state.lastPulseTick=now;
        }
        if(state.proxy==null)installProxy(player,state);
        // Vanilla can resume its cached target with PUNCH and no new START.
        // Three distinct held-input ticks distinguish that from an isolated click.
        if(!state.mining&&state.punchStreak>=3&&state.proxy!=null){
            var kind=target(player);
            if(kind!=Kind.NONE){
                state.started=now;state.stage=-1;state.kind=kind;state.mining=true;state.pulseStarted=true;
                player.level().playSound(null,state.proxy,SoundEvents.STONE_HIT,SoundSource.BLOCKS,.25F,.5F);
            }
        }
    }
    static boolean isMining(ServerPlayer player){var state=PLAYERS.get(player);return state!=null&&state.mining;}
    /** Returns true only for native break actions; inventory/drop actions keep their normal path. */
    public static boolean action(ServerPlayer player,ServerboundPlayerActionPacket packet){
        var action=packet.getAction();
        if(action!=ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK && action!=ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK
                && action!=ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK)return false;
        if(!player.getMainHandItem().is(Content.PHANTOM_PICKAXE))return false;
        player.connection.ackBlockChangesUpTo(packet.getSequence());
        if(!player.getAbilities().mayBuild || player.isSpectator())return true;
        var state=PLAYERS.get(player);
        if(action==ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK
                && state!=null && state.level==player.level()){
            clear(player,true);
            return true;
        }
        double reach=player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE)+1;
        if(player.getEyePosition().distanceToSqr(Vec3.atCenterOf(packet.getPos()))>reach*reach)return true;
        if(state!=null && state.level==player.level() && packet.getPos().equals(state.proxy)){
            if(action==ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK){
                var kind=target(player);
                if(kind!=Kind.NONE){
                    if(!state.mining || state.kind!=kind){
                        state.started=player.level().getGameTime();state.stage=-1;
                        player.level().playSound(player,state.proxy,SoundEvents.STONE_HIT,SoundSource.BLOCKS,.25F,.5F);
                    }
                    state.kind=kind;state.mining=true;state.lastPunch=player.level().getGameTime();
                    state.pulseStarted=false;state.punchStreak=0;state.lastPulseTick=Long.MIN_VALUE;
                }
            }
            sendProxy(player,state);
        }else restore(player,packet.getPos());
        return true;
    }
    static void tick(ServerPlayer player){
        var world=player.level();var state=PLAYERS.get(player);long now=world.getGameTime();
        if(state!=null){
            if(state.level!=world || !player.isAlive() || player.isSpectator() || !player.getAbilities().mayBuild || !player.getMainHandItem().is(Content.PHANTOM_PICKAXE)){
                clear(player,state.level==world);state=null;
            }else if(state.pulseStarted&&now-state.lastPunch>(state.kind==Kind.BRAINS?8:3)){
                state.mining=false;state.pulseStarted=false;state.punchStreak=0;state.lastPulseTick=Long.MIN_VALUE;state.stage=-1;
                if(state.cracks!=null){state.cracks.close();state.cracks=null;}
            }else if(now-state.lastPunch>25){clear(player,true);state=null;}
            else if(state.proxy!=null){
                var desired=proxyPosition(player);
                if(!desired.equals(state.proxy) || !realAir(world,state.proxy)){clear(player,true);state=null;}
                else if(state.mining){
                    var kind=target(player);
                    var brain=kind==Kind.BRAINS?Brains.aim(player).player():null;
                    if(kind!=state.kind || brain!=state.brainTarget){state.kind=kind;state.brainTarget=brain;state.started=now;state.stage=-1;if(state.cracks!=null){state.cracks.close();state.cracks=null;}}
                    if(kind!=Kind.NONE){
                        int duration=PhantomEnchantments.duration(player,miningTicks(kind));
                        int progress=(int)Math.clamp((now-state.started)*10/duration,0,9);
                        if(progress!=state.stage){state.stage=progress;if(kind==Kind.AIR)airCracks(state);else if(kind==Kind.BRAINS)headCracks(state);}
                        if(kind==Kind.BRAINS && state.crackModel!=null){
                            var head=Brains.head(state.brainTarget);
                            state.crackModel.setTranslation(head.center().subtract(state.brainTarget.position()).toVector3f());
                            state.crackModel.setLeftRotation(head.rotation());
                            state.crackModel.setScale(new Vector3f(headCrackSide(state.brainTarget)));
                            state.crackModel.startInterpolationIfDirty();
                        }
                        // The invisible LIGHT target supplies the native start hit,
                        // but omits normal terrain hit effects while held. Match
                        // stone's four-tick cadence and native volume/pitch.
                        if(now>state.started && (now-state.started)%4==0)
                            world.playSound(null,state.proxy,SoundEvents.STONE_HIT,SoundSource.BLOCKS,.25F,.5F);
                        if(now-state.started>=duration){complete(player,state);state.started=now;state.stage=-1;}
                        if(state.cracks!=null)state.cracks.tick((int)(now-state.started));
                    }
                }
                if(state!=null){if(state.outline!=null)state.outline.tick();if(now-state.lastRefresh>=10)sendProxy(player,state);}
            }
        }
        boolean night=solarNight(world);Boolean previousNight=SOLAR_VIEWS.put(player,night);
        if(previousNight==null||previousNight!=night)PhantomSkyClock.synchronize(player);
        PhantomSkyPresentation.update(player,sunHidden(world),moonHidden(world)||night,state!=null&&state.mining&&state.kind!=Kind.BRAINS?state.kind.id:0,state==null?-1:state.stage);
    }
    private static void installProxy(ServerPlayer player,Session state){
        if(target(player)==Kind.NONE)return;
        var pos=proxyPosition(player);
        if(!realAir(player.level(),pos))return;state.proxy=pos;state.outline=new PhantomOutlineMask(player,pos);sendProxy(player,state);
    }
    private static BlockPos proxyPosition(ServerPlayer player){
        double distance=Brains.aim(player).player()!=null?.75:4;
        return BlockPos.containing(player.getEyePosition().add(player.getLookAngle().scale(distance)));
    }
    private static boolean realAir(ServerLevel world,BlockPos pos){
        if(world.isOutsideBuildHeight(pos))return false;
        var chunk=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && chunk.getBlockState(pos).isAir();
    }
    private static void sendProxy(ServerPlayer player,Session state){
        if(state.proxy==null || state.level!=player.level() || !realAir(state.level,state.proxy))return;
        player.connection.send(new ClientboundBlockUpdatePacket(state.proxy,Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LEVEL,0)));
        state.lastRefresh=state.level.getGameTime();
    }
    public static void restore(ServerPlayer player,BlockPos pos){
        var world=player.level();if(world.isOutsideBuildHeight(pos))return;
        var chunk=world.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);if(chunk==null)return;
        // The outgoing block-state codec applies Polymer's mapping. Passing a
        // reserved carrier here would map it again into an ordinary vanilla hive.
        player.connection.send(new ClientboundBlockUpdatePacket(pos,chunk.getBlockState(pos)));
    }
    private static void airCracks(Session state){
        if(state.cracks==null){state.cracks=new WorldEffect(state.level,Vec3.atCenterOf(state.proxy));state.crackModel=state.cracks.model("phantom_cracks_0",new Vector3f(1));state.cracks.tick(0);}
        var stack=new ItemStack(Content.PHASE_ECHO);stack.set(net.minecraft.core.component.DataComponents.ITEM_MODEL,Govnoshevanie2.id("phantom_cracks_"+state.stage));state.crackModel.setItem(stack);
    }
    static float headCrackSide(ServerPlayer target){
        double side=Brains.head(target).side();
        if(!target.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty())
            // Native helmet geometry inflates an 8-pixel head by one pixel
            // on each side. The hat layer alone is only half as thick.
            side=Math.max(side,.625*target.getScale()*.9375);
        return (float)side+.003f;
    }
    private static void headCracks(Session state){
        if(state.brainTarget==null)return;
        if(state.cracks==null){state.cracks=new WorldEffect(state.brainTarget);
            state.crackModel=state.cracks.model("phantom_cracks_0",new Vector3f(headCrackSide(state.brainTarget)),
                    display->{display.setInterpolationDuration(3);display.setTeleportDuration(3);});}
        var stack=new ItemStack(Content.PHASE_ECHO);stack.set(net.minecraft.core.component.DataComponents.ITEM_MODEL,
                Govnoshevanie2.id("phantom_cracks_"+state.stage));state.crackModel.setItem(stack);
    }
    private static void complete(ServerPlayer player,Session state){
        if(!player.getAbilities().mayBuild || player.isSpectator())return;
        var world=player.level();var kind=target(player);if(kind!=state.kind || kind==Kind.NONE)return;
        if(kind==Kind.BRAINS){
            var target=Brains.aim(player).player();
            if(target==null || target!=state.brainTarget || !target.isAlive())return;
            if(!Brains.harvest(player,target)){if(state.cracks!=null){state.cracks.close();state.cracks=null;}return;}
        }else{
            var drop=player.getEyePosition().add(player.getLookAngle().scale(kind==Kind.AIR?4:200));
            if(!PhantomEnchantments.drop(player,drop,new ItemStack(kind.item())))return;
        }
        player.getMainHandItem().hurtAndBreak(1,player,net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        if(kind==Kind.SUN || kind==Kind.MOON){var data=sky(world);if(kind==Kind.SUN)data.sunUntil=nextTime(world.getDefaultClockTime(),18000);else data.moonUntil=nextTime(world.getDefaultClockTime(),6000);data.setDirty();}
        world.playSound(null,state.proxy,SoundEvents.STONE_BREAK,SoundSource.BLOCKS,1,.8F);
        if(state.cracks!=null){state.cracks.close();state.cracks=null;}
    }
    private static void clear(ServerPlayer player,boolean restore){
        var state=PLAYERS.remove(player);if(state==null)return;
        if(state.cracks!=null)state.cracks.close();
        if(state.outline!=null)state.outline.close();
        if(restore && state.level==player.level() && state.proxy!=null)restore(player,state.proxy);
    }
}
