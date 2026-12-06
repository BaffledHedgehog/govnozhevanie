package dev.govnoshevanie2;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Native chunk/entity recipient only. Never enters the player list or entity manager. */
public final class SurveillanceObserver extends ServerPlayer {
    public static final ScopedValue<ServerPlayer> CONSTRUCTING = ScopedValue.newInstance();
    private static final ScopedValue<Boolean> VIEW_PACKET = ScopedValue.newInstance();
    public final ServerPlayer owner;

    private SurveillanceObserver(ServerPlayer owner, ServerLevel level) {
        super(level.getServer(),level,owner.getGameProfile(),owner.clientInformation());
        this.owner=owner;
        new ServerGamePacketListenerImpl(level.getServer(),new net.minecraft.network.Connection(PacketFlow.SERVERBOUND) {
            @Override public boolean isConnected(){return owner.connection.isAcceptingMessages();}
            @Override public void send(Packet<?> packet,ChannelFutureListener listener,boolean flush){
                sendView(()->owner.connection.send(packet,listener));
            }
        },this,CommonListenerCookie.createInitial(owner.getGameProfile(),false));
        copyFlow(owner.connection.chunkSender,connection.chunkSender);
    }
    @Override public GameType gameMode(){return GameType.SPECTATOR;}
    @Override public net.minecraft.server.network.TextFilter getTextFilter(){return net.minecraft.server.network.TextFilter.DUMMY;}
    @Override public boolean shouldBeSaved(){return false;}
    static SurveillanceObserver create(ServerPlayer owner,ServerLevel level,Vec3 position) {
        var observer=ScopedValue.where(CONSTRUCTING,owner).call(()->new SurveillanceObserver(owner,level));
        observer.setPos(position);
        // Only the native recipient collections own this spectator, never gameplay/save collections.
        level.players().add(observer);
        ((dev.govnoshevanie2.mixin.SurveillanceViewMixin.TrackingMap)(Object)level.getChunkSource().chunkMap).gv2$cameraStatus(observer,true);
        return observer;
    }
    void moveView(Vec3 position) {
        setPos(position);level().getChunkSource().move(this);connection.chunkSender.sendNextChunks(this);
    }
    void close() {
        var map=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.TrackingMap)(Object)level().getChunkSource().chunkMap;
        for(var value:map.gv2$cameraTrackers().values())((RemoteSurveillanceView.Tracker)value).gv2$cameraUnpair(this);
        map.gv2$cameraStatus(this,false);level().players().remove(this);
        getTextFilter().leave();
    }
    public static void sendView(Runnable action){ScopedValue.where(VIEW_PACKET,true).run(action);}
    public static boolean viewPacket(){return VIEW_PACKET.isBound();}
    public static boolean pauseChunks(ServerPlayer player){return !(player instanceof SurveillanceObserver)&&RemoteSurveillanceView.foreign(player);}
    public static boolean acknowledge(ServerPlayer player,float rate){
        var observer=RemoteSurveillanceView.observer(player);
        if(observer==null)return false;
        observer.connection.chunkSender.onChunkBatchReceivedByClient(rate);return true;
    }
    static void copyFlow(PlayerChunkSender source,PlayerChunkSender destination){
        var from=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.ChunkFlowAccess)(Object)source;
        var to=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.ChunkFlowAccess)(Object)destination;
        // ACKs carry no dimension/sequence ID. Preserve the in-flight window while
        // discarding only dimension-specific pending positions on a scene change.
        to.gv2$rate(from.gv2$rate());to.gv2$quota(from.gv2$quota());
        to.gv2$unacknowledged(from.gv2$unacknowledged());to.gv2$window(from.gv2$window());
    }
    static void scene(ServerPlayer player,ServerLevel level) {
        sendView(()->{
            player.connection.send(new ClientboundRespawnPacket(player.createCommonSpawnInfo(level),(byte)3));
            player.level().getServer().getPlayerList().sendLevelInfo(player,level);
            player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.LEVEL_CHUNKS_LOAD_START,0));
        });
    }
    /** World packets have no dimension field. Never mix origin chunks/entities with the remote scene. */
    public static boolean originPacket(ServerPlayer player,Packet<?> packet){
        if(!pauseChunks(player)||viewPacket())return false;
        return packet instanceof ClientboundLevelChunkWithLightPacket || packet instanceof ClientboundLightUpdatePacket
            || packet instanceof ClientboundForgetLevelChunkPacket || packet instanceof ClientboundChunksBiomesPacket
            || packet instanceof ClientboundSetChunkCacheCenterPacket || packet instanceof ClientboundChunkBatchStartPacket
            || packet instanceof ClientboundChunkBatchFinishedPacket || packet instanceof ClientboundBlockUpdatePacket
            || packet instanceof ClientboundSectionBlocksUpdatePacket || packet instanceof ClientboundBlockEntityDataPacket
            || packet instanceof ClientboundBlockDestructionPacket || packet instanceof ClientboundBlockEventPacket
            || packet instanceof ClientboundAddEntityPacket || packet instanceof ClientboundMoveEntityPacket
            || packet instanceof ClientboundEntityPositionSyncPacket || packet instanceof ClientboundTeleportEntityPacket
            || packet instanceof ClientboundRemoveEntitiesPacket || packet instanceof ClientboundRotateHeadPacket
            || packet instanceof ClientboundSetEntityDataPacket || packet instanceof ClientboundSetEntityMotionPacket
            || packet instanceof ClientboundSetEquipmentPacket || packet instanceof ClientboundSetPassengersPacket
            || packet instanceof ClientboundSetCameraPacket || packet instanceof ClientboundAnimatePacket
            || packet instanceof ClientboundEntityEventPacket || packet instanceof ClientboundDamageEventPacket
            || packet instanceof ClientboundLevelParticlesPacket || packet instanceof ClientboundLevelEventPacket
            || packet instanceof ClientboundSoundPacket || packet instanceof ClientboundSoundEntityPacket
            || packet instanceof ClientboundExplodePacket || packet instanceof ClientboundSetTimePacket
            || packet instanceof ClientboundGameEventPacket || packet instanceof ClientboundPlayerPositionPacket;
    }
}
