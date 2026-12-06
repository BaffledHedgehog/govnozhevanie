package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RemoteSurveillanceView;
import dev.govnoshevanie2.SurveillanceObserver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

public final class SurveillanceViewMixin {
    private SurveillanceViewMixin() {}
    @Mixin(net.minecraft.world.entity.Mob.class)
    public interface MobPersistence {
        @org.spongepowered.asm.mixin.gen.Accessor("persistenceRequired") void gv2$cameraPersistence(boolean value);
    }
    @Mixin(value=ServerGamePacketListenerImpl.class,priority=1200)
    public abstract static class Connection {
        @Shadow public ServerPlayer player;
        @Inject(method="handleMovePlayer",at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true)
        private void surveillanceLook(ServerboundMovePlayerPacket packet,CallbackInfo ci) {if(RemoteSurveillanceView.look(player,packet))ci.cancel();}
        @Inject(method="handlePlayerInput",at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true)
        private void surveillanceInput(ServerboundPlayerInputPacket packet,CallbackInfo ci) {if(RemoteSurveillanceView.input(player,packet.input()))ci.cancel();}
        @Inject(method="handleChunkBatchReceived",at=@At("HEAD"),cancellable=true)
        private void surveillanceBatch(ServerboundChunkBatchReceivedPacket packet,CallbackInfo ci) {
            net.minecraft.network.protocol.PacketUtils.ensureRunningOnSameThread(packet,(ServerGamePacketListenerImpl)(Object)this,player.level());
            if(SurveillanceObserver.acknowledge(player,packet.desiredChunksPerTick()))ci.cancel();
        }
        @Inject(method={"handleUseItem","handleUseItemOn","handleInteract","handlePlayerAction","handlePlayerCommand","handlePlayerAbilities","handleMoveVehicle","handleContainerClick","handleContainerButtonClick","handleSetCreativeModeSlot"},at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true)
        private void surveillanceActions(@Coerce Packet<?> packet,CallbackInfo ci) {if(RemoteSurveillanceView.active(player))ci.cancel();}
    }
    @Mixin(net.minecraft.server.network.ServerCommonPacketListenerImpl.class)
    public abstract static class Presentation {
        @Inject(method="send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",at=@At("HEAD"),cancellable=true)
        private void surveillanceOrigin(Packet<?> packet,io.netty.channel.ChannelFutureListener listener,CallbackInfo ci){
            if((Object)this instanceof ServerGamePacketListenerImpl connection && SurveillanceObserver.originPacket(connection.player,packet))ci.cancel();
        }
        @ModifyVariable(method="send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",at=@At("HEAD"),argsOnly=true)
        private Packet<?> surveillancePresentation(Packet<?> packet) {return (Object)this instanceof ServerGamePacketListenerImpl connection?RemoteSurveillanceView.presentation(connection.player,packet):packet;}
    }
    @Mixin(ChunkMap.class)
    public abstract static class Chunks {
        @Inject(method="skipPlayer",at=@At("HEAD"),cancellable=true)
        private void surveillanceRecipient(ServerPlayer player,CallbackInfoReturnable<Boolean> cir){if(player instanceof SurveillanceObserver)cir.setReturnValue(false);}
        @Redirect(method={"move","updatePlayerPos","updatePlayerStatus"},at=@At(value="INVOKE",target="Lnet/minecraft/core/SectionPos;of(Lnet/minecraft/world/level/entity/EntityAccess;)Lnet/minecraft/core/SectionPos;"))
        private SectionPos surveillanceSection(EntityAccess entity) {return entity instanceof ServerPlayer player?SectionPos.of(BlockPos.containing(RemoteSurveillanceView.trackingPosition(player))):SectionPos.of(entity);}
        @Redirect(method="updateChunkTracking",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;chunkPosition()Lnet/minecraft/world/level/ChunkPos;"))
        private ChunkPos surveillanceChunk(ServerPlayer player) {return ChunkPos.containing(BlockPos.containing(RemoteSurveillanceView.trackingPosition(player)));}
    }
    @Mixin(targets="net.minecraft.server.level.ChunkMap$TrackedEntity")
    public abstract static class Entities implements RemoteSurveillanceView.Tracker {
        @Shadow @org.spongepowered.asm.mixin.Final private net.minecraft.world.entity.Entity entity;
        @Shadow public abstract void removePlayer(ServerPlayer player);
        @Shadow public abstract void updatePlayer(ServerPlayer player);
        public void gv2$cameraUnpair(ServerPlayer player) { removePlayer(player); }
        public void gv2$cameraPair(ServerPlayer player) { updatePlayer(player); }
        @Inject(method="updatePlayer",at=@At("HEAD"),cancellable=true)
        private void surveillanceHideTarget(ServerPlayer player,CallbackInfo ci) {
            if(RemoteSurveillanceView.hideTracked(player,entity))ci.cancel();
        }
        @Redirect(method="updatePlayer",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;position()Lnet/minecraft/world/phys/Vec3;"))
        private Vec3 surveillanceEntityView(ServerPlayer player) {return RemoteSurveillanceView.trackingPosition(player);}
    }
    @Mixin(ChunkMap.class)
    public interface TrackingMap {
        @org.spongepowered.asm.mixin.gen.Accessor("entityMap")
        it.unimi.dsi.fastutil.ints.Int2ObjectMap<?> gv2$cameraTrackers();
        @org.spongepowered.asm.mixin.gen.Invoker("updatePlayerStatus") void gv2$cameraStatus(ServerPlayer player,boolean present);
    }
    @Mixin(net.minecraft.server.network.PlayerChunkSender.class)
    public abstract static class ChunkSender {
        @Inject(method="sendNextChunks",at=@At("HEAD"),cancellable=true)
        private void surveillancePause(ServerPlayer player,CallbackInfo ci){if(SurveillanceObserver.pauseChunks(player))ci.cancel();}
    }
    @Mixin(ServerGamePacketListenerImpl.class)
    public interface SenderAccess {
        @org.spongepowered.asm.mixin.gen.Accessor("chunkSender") @org.spongepowered.asm.mixin.Mutable
        void gv2$cameraSender(net.minecraft.server.network.PlayerChunkSender sender);
    }
    @Mixin(net.minecraft.server.network.PlayerChunkSender.class)
    public interface ChunkFlowAccess {
        @org.spongepowered.asm.mixin.gen.Accessor("desiredChunksPerTick") float gv2$rate();
        @org.spongepowered.asm.mixin.gen.Accessor("desiredChunksPerTick") void gv2$rate(float value);
        @org.spongepowered.asm.mixin.gen.Accessor("batchQuota") float gv2$quota();
        @org.spongepowered.asm.mixin.gen.Accessor("batchQuota") void gv2$quota(float value);
        @org.spongepowered.asm.mixin.gen.Accessor("unacknowledgedBatches") int gv2$unacknowledged();
        @org.spongepowered.asm.mixin.gen.Accessor("unacknowledgedBatches") void gv2$unacknowledged(int value);
        @org.spongepowered.asm.mixin.gen.Accessor("maxUnacknowledgedBatches") int gv2$window();
        @org.spongepowered.asm.mixin.gen.Accessor("maxUnacknowledgedBatches") void gv2$window(int value);
    }
    @Mixin(net.minecraft.server.players.PlayerList.class)
    public abstract static class ObserverConstruction {
        @Inject(method="getPlayerStats",at=@At("HEAD"),cancellable=true)
        private void surveillanceStats(net.minecraft.world.entity.player.Player player,CallbackInfoReturnable<net.minecraft.stats.ServerStatsCounter> cir){
            if(SurveillanceObserver.CONSTRUCTING.isBound())cir.setReturnValue(SurveillanceObserver.CONSTRUCTING.get().getStats());
        }
        @Inject(method="getPlayerAdvancements",at=@At("HEAD"),cancellable=true)
        private void surveillanceAdvancements(ServerPlayer player,CallbackInfoReturnable<net.minecraft.server.PlayerAdvancements> cir){
            if(SurveillanceObserver.CONSTRUCTING.isBound())cir.setReturnValue(SurveillanceObserver.CONSTRUCTING.get().getAdvancements());
        }
    }
    @Mixin(net.minecraft.server.players.PlayerList.class)
    public abstract static class Sounds {
        @Inject(method="broadcast",at=@At("TAIL"))
        private void surveillanceForeignSound(net.minecraft.world.entity.player.Player except,double x,double y,double z,double radius,net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,Packet<?> packet,CallbackInfo ci){
            RemoteSurveillanceView.broadcast(dimension,except,new Vec3(x,y,z),radius,packet);
        }
        @Inject(method="broadcastAll(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/resources/ResourceKey;)V",at=@At("TAIL"))
        private void surveillanceForeignWorld(Packet<?> packet,net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,CallbackInfo ci){
            RemoteSurveillanceView.broadcast(dimension,null,null,0,packet);
        }
        @Redirect(method="broadcast",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;getX()D"))
        private double surveillanceSoundX(ServerPlayer player) {return RemoteSurveillanceView.viewpoint(player).x;}
        @Redirect(method="broadcast",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;getY()D"))
        private double surveillanceSoundY(ServerPlayer player) {return RemoteSurveillanceView.viewpoint(player).y;}
        @Redirect(method="broadcast",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;getZ()D"))
        private double surveillanceSoundZ(ServerPlayer player) {return RemoteSurveillanceView.viewpoint(player).z;}
    }
    @Mixin(ServerLevel.class)
    public abstract static class Effects {
        @Redirect(method="sendParticles(Lnet/minecraft/server/level/ServerPlayer;ZDDDLnet/minecraft/network/protocol/Packet;)Z",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;blockPosition()Lnet/minecraft/core/BlockPos;"))
        private BlockPos surveillanceParticles(ServerPlayer player) {return BlockPos.containing(RemoteSurveillanceView.viewpoint(player));}
        @Redirect(method="explode",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerPlayer;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
        private double surveillanceExplosion(ServerPlayer player,Vec3 center) {return RemoteSurveillanceView.viewpoint(player).distanceToSqr(center);}
    }
}
