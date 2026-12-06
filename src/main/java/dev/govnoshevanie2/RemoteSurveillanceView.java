package dev.govnoshevanie2;

import com.mojang.datafixers.util.Pair;
import dev.govnoshevanie2.mixin.MannequinAccessor;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.*;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.*;
import java.util.*;

/** A recipient-only native mount moves the client's eyes; the real body stays vulnerable. */
public final class RemoteSurveillanceView {
    public interface Tracker {
        void gv2$cameraUnpair(ServerPlayer player);
        void gv2$cameraPair(ServerPlayer player);
    }
    public static boolean hideTracked(ServerPlayer player, Entity entity) {
        if(player instanceof SurveillanceObserver observer)player=observer.owner;
        var session=SESSIONS.get(player);
        return session!=null && (session.attached && session.target==entity || session.observer!=null && entity.level()==session.origin);
    }
    private static Tracker tracker(Session session) {
        return (Tracker)((dev.govnoshevanie2.mixin.SurveillanceViewMixin.TrackingMap)(Object)
                session.level.getChunkSource().chunkMap).gv2$cameraTrackers().get(session.target.getId());
    }
    private static final TicketType TICKET = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("surveillance_view"), new TicketType(TicketType.NO_TIMEOUT, TicketType.FORCED.flags()));
    private static final Map<ServerPlayer, Session> SESSIONS = new IdentityHashMap<>();
    private static final Map<Lease, Integer> LEASES = new HashMap<>();
    private record Lease(ServerLevel level, ChunkPos chunk, int radius) {}
    private static final class Session {
        final ServerPlayer player;
        final SurveillanceCameras.Link link;
        final int born;
        final ServerLevel level;
        final ServerLevel origin;
        SurveillanceObserver observer;
        LivingEntity target;
        Lease body, remote;
        Display.ItemDisplay seat;
        Operator mirror;
        PlayerTeam hiddenTeam;
        boolean attached;
        float yaw, pitch;
        final EnumMap<EquipmentSlot, ItemStack> appearance = new EnumMap<>(EquipmentSlot.class);
        Session(ServerPlayer player, SurveillanceCameras.Link link) {
            this.player=player; this.link=link; origin=player.level();
            level=origin.getServer().getLevel(link.position().dimension());born=origin.getServer().getTickCount();
            yaw=player.getYRot(); pitch=player.getXRot();
        }
    }
    private static final class Operator extends Mannequin {
        final ServerPlayer owner;
        Operator(ServerPlayer owner) {
            super(owner.level()); this.owner=owner;
            setNoGravity(true);
            ((MannequinAccessor)(Object)this).gv2SetProfile(owner.getProfile());
            ((MannequinAccessor)(Object)this).phaseleonHideDescription(true);
            setMainArm(owner.getMainArm()); sync();
        }
        void sync() {
            setPos(owner.position()); setYRot(owner.getYRot()); setXRot(owner.getXRot());
            setYBodyRot(owner.yBodyRot); setYHeadRot(owner.getYHeadRot()); setPose(owner.getPose());
            byte layers=0; for(var part:PlayerModelPart.values()) if(owner.isModelPartShown(part)) layers|=(byte)part.getMask();
            getEntityData().set(DATA_PLAYER_MODE_CUSTOMISATION,layers); setInvisible(owner.isInvisible());
        }
        @Override public boolean shouldBeSaved() { return false; }
    }
    private RemoteSurveillanceView() {}
    static void initialize() { /* Register the native ticket before registries are frozen. */ }
    public static boolean active(ServerPlayer player) { return SESSIONS.containsKey(player); }
    public static boolean foreign(ServerPlayer player){var s=SESSIONS.get(player);return s!=null && s.observer!=null;}
    public static SurveillanceObserver observer(ServerPlayer player){var s=SESSIONS.get(player);return s==null?null:s.observer;}
    public static void broadcast(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,Entity except,Vec3 at,double radius,Packet<?> packet){
        for(var s:SESSIONS.values())if(s.observer!=null&&s.level.dimension().equals(dimension)&&s.player!=except
                && (at==null||s.observer.position().distanceToSqr(at)<radius*radius))
            SurveillanceObserver.sendView(()->s.player.connection.send(packet));
    }
    static int leaseCount() { return LEASES.size(); }
    public static void start(ServerPlayer player, LivingEntity target, String id) { start(player, SurveillanceCameras.describe(id,target)); }
    static void start(ServerPlayer player, SurveillanceCameras.Link link) {
        stop(player);
        if(!player.isAlive() || player.isSpectator() || player.isPassenger()) { SurveillanceCameras.message(player,"unavailable"); return; }
        if(player.level().getServer().getLevel(link.position().dimension())==null){SurveillanceCameras.message(player,"unavailable");return;}
        var s=new Session(player,link); SESSIONS.put(player,s);
        s.body=acquire(new Lease(s.origin,player.chunkPosition(),2));
        s.remote=acquire(new Lease(s.level,ChunkPos.containing(link.position().pos()),0));
        // Native asynchronous entity loading is allowed to finish before resolving the saved UUID.
        // Never generate/search neighbouring chunks, and cancellation owns no lasting ticket.
        s.level.getChunkSource().addTicketAndLoadWithRadius(TICKET,s.remote.chunk(),0);
        player.stopUsingItem(); player.setLastClientInput(Input.EMPTY); player.setShiftKeyDown(false); player.setSprinting(false);
        if(s.level!=s.origin){
            SurveillanceObserver.scene(player,s.level);
            s.observer=SurveillanceObserver.create(player,s.level,Vec3.atCenterOf(link.position().pos()));
        }
        SurveillanceCameras.message(player,"loading");
    }
    private static Lease acquire(Lease key) {
        if(LEASES.merge(key,1,Integer::sum)==1) key.level().getChunkSource().addTicketWithRadius(TICKET,key.chunk(),key.radius());
        return key;
    }
    private static void release(Lease key) {
        if(key==null) return;
        int next=LEASES.getOrDefault(key,1)-1;
        if(next>0) LEASES.put(key,next);
        else { LEASES.remove(key); key.level().getChunkSource().removeTicketWithRadius(TICKET,key.chunk(),key.radius()); }
    }
    private static Lease moveLease(Lease previous, Lease next) {
        if(next.equals(previous)) return previous;
        acquire(next); release(previous); return next;
    }
    public static Vec3 trackingPosition(ServerPlayer player) {
        var s=SESSIONS.get(player);
        return s==null || s.level!=player.level()?player.position():s.target==null?Vec3.atCenterOf(s.link.position().pos()):s.target.position();
    }
    public static Vec3 viewpoint(ServerPlayer player) {
        var s=SESSIONS.get(player); return s!=null && s.target!=null && s.level==player.level()?s.target.getEyePosition():player.position();
    }
    public static boolean look(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        var s=SESSIONS.get(player); if(s==null)return false;
        float yaw=packet.getYRot(s.yaw),pitch=packet.getXRot(s.pitch);
        if(Float.isFinite(yaw)&&Float.isFinite(pitch)){s.yaw=Mth.wrapDegrees(yaw);s.pitch=Mth.clamp(pitch,-90,90);}
        return true;
    }
    public static boolean input(ServerPlayer player, Input input) {
        if(!active(player))return false;
        player.setLastClientInput(Input.EMPTY);player.setShiftKeyDown(false);player.setSprinting(false);
        if(input.shift())stop(player); return true;
    }
    public static void tick() {
        for(var s:List.copyOf(SESSIONS.values())) {
            var p=s.player;
            if(!p.isAlive()||p.isRemoved()||p.isSpectator()||p.level()!=s.origin||p.isPassenger()
                    ||p.level().getServer().getPlayerList().getPlayer(p.getUUID())!=p
                    ||!SurveillanceCameras.data(p.level().getServer()).links.containsKey(s.link.id())) { stop(p);continue; }
            s.body=moveLease(s.body,new Lease(s.origin,p.chunkPosition(),2));
            if(s.target==null) {
                var entity=s.level.getEntity(s.link.entity());
                if(entity instanceof LivingEntity living && living.isAlive() && s.link.id().equals(SurveillanceCameras.bug(living))) s.target=living;
                else if(s.level.getServer().getTickCount()-s.born>200) { stop(p);SurveillanceCameras.message(p,"unavailable");continue; }
            }
            if(s.target!=null) {
                if(!s.target.isAlive()||s.target.isRemoved()||s.target.level()!=s.level||!s.link.id().equals(SurveillanceCameras.bug(s.target))) {stop(p);continue;}
                s.remote=moveLease(s.remote,new Lease(s.level,s.target.chunkPosition(),0));
            }
            p.setLastClientInput(Input.EMPTY);
            var recipient=s.observer==null?p:s.observer;
            if(s.observer==null)p.level().getChunkSource().move(p);
            else s.observer.moveView(s.target==null?Vec3.atCenterOf(s.link.position().pos()):s.target.position());
            if(s.target==null)continue;
            if(!s.attached && s.level.getServer().getTickCount()-s.born>=2
                    && (s.target==p || net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(s.target).contains(recipient))) SurveillanceObserver.sendView(()->attach(s));
            if(s.attached) SurveillanceObserver.sendView(()->{ positionSeat(s);p.connection.send(ClientboundEntityPositionSyncPacket.of(s.seat)); if(s.mirror!=null)updateMirror(s); });
        }
    }
    private static void positionSeat(Session s) {
        var dimensions=s.player.getDimensions(Pose.STANDING);
        double eye=s.seat.getPassengerRidingPosition(s.player).y-s.seat.getY()
                -dimensions.attachments().getClamped(EntityAttachment.VEHICLE,0,s.player.getYRot()).y+dimensions.eyeHeight();
        s.seat.setPos(s.target.getEyePosition().add(0,-eye,0));
    }
    private static void add(ServerPlayer player,Entity entity,EntityType<?> type) {
        player.connection.send(new ClientboundAddEntityPacket(entity.getId(),entity.getUUID(),entity.getX(),entity.getY(),entity.getZ(),entity.getXRot(),entity.getYRot(),type,0,Vec3.ZERO,entity.getYHeadRot()));
        var values=entity.getEntityData().getNonDefaultValues();if(values!=null&&!values.isEmpty())player.connection.send(new ClientboundSetEntityDataPacket(entity.getId(),values));
    }
    private static void attach(Session s) {
        var p=s.player;s.seat=new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY,s.level);positionSeat(s);
        add(p,s.seat,EntityTypes.ITEM_DISPLAY);p.connection.send(passengers(s.seat.getId(),p.getId()));p.connection.send(new ClientboundSetCameraPacket(p));
        p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.CHANGE_GAME_MODE,GameType.SPECTATOR.getId()));p.onUpdateAbilities();
        if(s.observer==null){s.mirror=new Operator(p);add(p,s.mirror,EntityTypes.MANNEQUIN);}
        s.hiddenTeam=new PlayerTeam(new Scoreboard(),"gv2cam"+Integer.toHexString(s.seat.getId()));s.hiddenTeam.setSeeFriendlyInvisibles(false);s.hiddenTeam.getPlayers().add(p.getScoreboardName());
        p.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(s.hiddenTeam,true));s.attached=true;
        // Use native unpairing so Polymer's separate body displays disappear too.
        var tracker=tracker(s);if(tracker!=null)tracker.gv2$cameraUnpair(s.observer==null?p:s.observer);
        p.connection.send(selfFlags(p,true));
        var empty=new ArrayList<Pair<EquipmentSlot,ItemStack>>();for(var slot:EquipmentSlot.values())empty.add(Pair.of(slot,ItemStack.EMPTY));
        p.connection.send(new ClientboundSetEquipmentPacket(p.getId(),empty));if(s.mirror!=null)updateMirror(s);SurveillanceCameras.message(p,"watching");
    }
    private static void updateMirror(Session s) {
        var body=s.mirror;var p=s.player;var old=body.position();float yaw=body.getYRot(),pitch=body.getXRot(),head=body.getYHeadRot();body.sync();
        if(!old.equals(body.position())||yaw!=body.getYRot()||pitch!=body.getXRot())p.connection.send(ClientboundEntityPositionSyncPacket.of(body));
        if(head!=body.getYHeadRot())p.connection.send(new ClientboundRotateHeadPacket(body,(byte)Mth.floor(body.getYHeadRot()*256/360)));
        var dirty=body.getEntityData().packDirty();if(dirty!=null)p.connection.send(new ClientboundSetEntityDataPacket(body.getId(),dirty));
        var changes=new ArrayList<Pair<EquipmentSlot,ItemStack>>();
        for(var slot:EquipmentSlot.values()) {var actual=p.getItemBySlot(slot);var previous=s.appearance.get(slot);if(previous==null||!ItemStack.matches(previous,actual)){var copy=actual.copy();s.appearance.put(slot,copy);changes.add(Pair.of(slot,copy));}}
        if(!changes.isEmpty())p.connection.send(new ClientboundSetEquipmentPacket(body.getId(),changes));
    }
    private static ClientboundSetEntityDataPacket selfFlags(ServerPlayer player,boolean hide) {
        byte flags=0;var values=player.getEntityData().getNonDefaultValues();if(values!=null)for(var value:values)if(value.id()==0)flags=(Byte)value.value();
        if(hide)flags=(byte)((flags|0x20)&~0x40);
        return new ClientboundSetEntityDataPacket(player.getId(),List.of(new SynchedEntityData.DataValue<>(0,EntityDataSerializers.BYTE,flags)));
    }
    /** Keep this illusion private even when native equipment, effects or scoreboard updates arrive. */
    @SuppressWarnings({"rawtypes","unchecked"})
    public static Packet<?> presentation(ServerPlayer player,Packet<?> packet) {
        var s=SESSIONS.get(player);if(s==null)return packet;
        if(packet instanceof ClientboundBundlePacket bundle){var children=new ArrayList<Packet<? super ClientGamePacketListener>>();for(var child:bundle.subPackets())if(!SurveillanceObserver.originPacket(player,child))children.add((Packet)presentation(player,child));return new ClientboundBundlePacket(children);}
        if(!s.attached)return packet;
        if(packet instanceof ClientboundSetEntityDataPacket data&&data.id()==player.getId()) {
            var fields=new ArrayList<SynchedEntityData.DataValue<?>>();for(var field:data.packedItems())fields.add(field.id()==0?new SynchedEntityData.DataValue<>(0,EntityDataSerializers.BYTE,(byte)(((Byte)field.value()|0x20)&~0x40)):field);
            return new ClientboundSetEntityDataPacket(data.id(),fields);
        }
        if(packet instanceof ClientboundSetEquipmentPacket equipment&&equipment.getEntity()==player.getId())return new ClientboundSetEquipmentPacket(player.getId(),equipment.getSlots().stream().map(pair->Pair.of(pair.getFirst(),ItemStack.EMPTY)).toList());
        if(packet instanceof ClientboundSetPlayerTeamPacket team&&s.hiddenTeam!=null&&!team.getName().equals(s.hiddenTeam.getName())&&team.getPlayerAction()==ClientboundSetPlayerTeamPacket.Action.ADD&&team.getPlayers().contains(player.getScoreboardName()))return new ClientboundBundlePacket(List.of(team,ClientboundSetPlayerTeamPacket.createPlayerPacket(s.hiddenTeam,player.getScoreboardName(),ClientboundSetPlayerTeamPacket.Action.ADD)));
        return packet;
    }
    private static ClientboundSetPassengersPacket passengers(int entity,int... ids) {
        var buffer=new FriendlyByteBuf(Unpooled.buffer());try{buffer.writeVarInt(entity);buffer.writeVarIntArray(ids);return ClientboundSetPassengersPacket.STREAM_CODEC.decode(buffer);}finally{buffer.release();}
    }
    public static void stop(ServerPlayer player) {
        var s=SESSIONS.remove(player);if(s==null)return;release(s.body);release(s.remote);
        if(s.observer!=null)s.observer.close();
        player.setLastClientInput(Input.EMPTY);player.setShiftKeyDown(false);
        if(player.isRemoved()||player.level().getServer().getPlayerList().getPlayer(player.getUUID())!=player)return;
        if(s.attached) {
            player.connection.send(passengers(s.seat.getId()));player.connection.send(new ClientboundRemoveEntitiesPacket(s.mirror==null?new int[]{s.seat.getId()}:new int[]{s.seat.getId(),s.mirror.getId()}));
            player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(s.hiddenTeam));
            if(player.getTeam()!=null)player.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(player.getTeam(),player.getScoreboardName(),ClientboundSetPlayerTeamPacket.Action.ADD));
            player.connection.send(selfFlags(player,false));var restored=new ArrayList<Pair<EquipmentSlot,ItemStack>>();for(var slot:EquipmentSlot.values())restored.add(Pair.of(slot,player.getItemBySlot(slot).copy()));
            player.connection.send(new ClientboundSetEquipmentPacket(player.getId(),restored));player.connection.send(new ClientboundSetCameraPacket(player));
            player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.CHANGE_GAME_MODE,player.gameMode.getGameModeForPlayer().getId()));player.onUpdateAbilities();
            player.containerMenu.sendAllDataToRemote();
        }
        if(s.observer!=null){
            SurveillanceObserver.scene(player,player.level());
            var sender=new net.minecraft.server.network.PlayerChunkSender(false);
            SurveillanceObserver.copyFlow(s.observer.connection.chunkSender,sender);
            ((dev.govnoshevanie2.mixin.SurveillanceViewMixin.SenderAccess)(Object)player.connection).gv2$cameraSender(sender);
            var map=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.TrackingMap)(Object)player.level().getChunkSource().chunkMap;
            for(var value:map.gv2$cameraTrackers().values())((Tracker)value).gv2$cameraUnpair(player);
            map.gv2$cameraStatus(player,false);map.gv2$cameraStatus(player,true);
            for(var value:map.gv2$cameraTrackers().values())((Tracker)value).gv2$cameraPair(player);
            player.onUpdateAbilities();player.containerMenu.sendAllDataToRemote();
        }
        // Loading also suppresses client movement. Reconcile prediction when cancelled
        // before attachment, otherwise the next movement packet could move the real body.
        player.connection.teleport(player.getX(),player.getY(),player.getZ(),s.yaw,s.pitch);
        player.level().getChunkSource().move(player);
        if(s.attached && s.target!=null && !s.target.isRemoved()) {
            var tracker=tracker(s);if(tracker!=null)tracker.gv2$cameraPair(player);
        }
    }
    public static void stopTarget(String id) { for(var s:List.copyOf(SESSIONS.values()))if(s.link.id().equals(id))stop(s.player); }
    public static void stopAll() { for(var p:List.copyOf(SESSIONS.keySet()))stop(p); }
}
