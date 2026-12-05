package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.impl.networking.UntrackedPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native movement anomaly control, strong-impulse tolerance, and solid endpoint rejection. */
public final class StrongKnockbackProbe implements ModInitializer {
    private final Map<String,Boolean> checks = new LinkedHashMap<>();
    private final List<ServerPlayer> owned = new ArrayList<>();
    private void check(String name, boolean value) { checks.put(name,value); if (!value) throw new AssertionError(name); }
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            var level = server.overworld();
            var spawn = level.getLevelData().getRespawnData().pos();
            BlockPos start = new BlockPos((spawn.getX() & ~15)+8,300,(spawn.getZ() & ~15)+3);
            List<BlockPos> wall = List.of(start.offset(0,0,2),start.offset(0,1,2));
            boolean placed = false;
            String error = null;
            try {
                level.getChunk(start);
                check("fixture loads only its single test chunk", level.getChunkSource().getChunkNow(start.getX()>>4,start.getZ()>>4)!=null);
                check("fixture wall cells were air", wall.stream().allMatch(p -> level.getBlockState(p).isAir()));
                wall.forEach(p -> level.setBlock(p,Blocks.STONE.defaultBlockState(),3)); placed=true;
                var ordinary = actor(level,start);
                ordinary.knockback(1,0,-1,ordinary.damageSources().generic(),1,true);
                check("ordinary knockback has no extra grace",!ordinary.isInPostImpulseGraceTime());

                var control = actor(level,start);
                control.knockback(500,0,-1,control.damageSources().generic(),1,true);
                control.resetCurrentImpulseContext();
                var controlWire = new Capture(control);
                move(controlWire,start,6);
                check("without grace native path mismatch rolls back", controlWire.corrected() && control.getZ()<start.getZ()+2);

                var allowed = actor(level,start);
                allowed.knockback(500,0,-1,allowed.damageSources().generic(),1,true);
                check("strong knockback receives native grace",allowed.isInPostImpulseGraceTime());
                check("grace does not grant fall immunity",!allowed.isIgnoringFallDamageFromCurrentImpulse());
                var allowedWire = new Capture(allowed);
                move(allowedWire,start,6);
                check("strong impulse reaches clear endpoint without rollback",!allowedWire.corrected() && Math.abs(allowed.getZ()-(start.getZ()+6.5))<.001);

                var solid = actor(level,start);
                solid.knockback(500,0,-1,solid.damageSources().generic(),1,true);
                var solidWire = new Capture(solid);
                move(solidWire,start,2);
                check("solid endpoint remains rejected",solidWire.corrected() && solid.getZ()<start.getZ()+2);

                var immune = actor(level,start);
                immune.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                immune.knockback(500,0,-1,immune.damageSources().generic(),1,true);
                check("full resistance still prevents knockback",immune.getDeltaMovement().length()==0 && !immune.isInPostImpulseGraceTime());
            } catch (Throwable failure) { error=failure.toString(); failure.printStackTrace(); }
            finally {
                for (var player:owned) player.discard();
                if (placed) wall.forEach(p -> level.setBlock(p,Blocks.AIR.defaultBlockState(),3));
            }
            try {
                Map<String,Object> report=new LinkedHashMap<>(); report.put("status",error==null?"PASS":"FAIL");report.put("checks",checks);
                if(error!=null)report.put("error",error);
                Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } catch(Exception failure) { throw new RuntimeException(failure); }
        });
    }
    private ServerPlayer actor(ServerLevel level,BlockPos start) {
        var player=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"HighKBProbe"));owned.add(player);
        player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);
        player.setPos(start.getX()+.5,start.getY(),start.getZ()+.5);player.setDeltaMovement(Vec3.ZERO);
        level.addNewPlayer(player);
        return player;
    }
    private static void move(Capture wire,BlockPos start,int distance) {
        wire.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(start.getX()+.5,start.getY(),start.getZ()+distance+.5,false,false));
    }
    private static final class Capture extends ServerGamePacketListenerImpl implements UntrackedPacketListener {
        private final List<Packet<?>> packets = new ArrayList<>();
        Capture(ServerPlayer player) {
            super(player.level().getServer(),new Connection(PacketFlow.SERVERBOUND),player,
                    CommonListenerCookie.createInitial(player.getGameProfile(),false));player.connection=this;
        }
        @Override public boolean hasClientLoaded() { return true; }
        @Override public boolean isAcceptingMessages() { return true; }
        @Override public void send(Packet<?> packet) { packets.add(packet); }
        @Override public void send(Packet<?> packet,io.netty.channel.ChannelFutureListener listener) { packets.add(packet); }
        boolean corrected() { return packets.stream().anyMatch(p -> p instanceof ClientboundPlayerPositionPacket); }
    }
}
