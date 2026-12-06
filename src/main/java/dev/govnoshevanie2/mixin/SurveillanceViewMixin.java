package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RemoteSurveillanceView;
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
        @Inject(method={"handleUseItem","handleUseItemOn","handleInteract","handlePlayerAction","handlePlayerCommand","handlePlayerAbilities","handleMoveVehicle","handleContainerClick","handleContainerButtonClick","handleSetCreativeModeSlot"},at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true)
        private void surveillanceActions(@Coerce Packet<?> packet,CallbackInfo ci) {if(RemoteSurveillanceView.active(player))ci.cancel();}
    }
    @Mixin(net.minecraft.server.network.ServerCommonPacketListenerImpl.class)
    public abstract static class Presentation {
        @ModifyVariable(method="send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",at=@At("HEAD"),argsOnly=true)
        private Packet<?> surveillancePresentation(Packet<?> packet) {return (Object)this instanceof ServerGamePacketListenerImpl connection?RemoteSurveillanceView.presentation(connection.player,packet):packet;}
    }
    @Mixin(ChunkMap.class)
    public abstract static class Chunks {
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
    }
    @Mixin(net.minecraft.server.players.PlayerList.class)
    public abstract static class Sounds {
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
