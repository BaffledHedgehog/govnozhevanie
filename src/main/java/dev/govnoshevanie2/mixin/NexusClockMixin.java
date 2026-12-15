package dev.govnoshevanie2.mixin;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.server.players.PlayerList;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.world.clock.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import com.llamalad7.mixinextras.sugar.Local;
public final class NexusClockMixin {
    @Mixin(PlayerList.class) public static abstract class Sync {
        @Redirect(method="sendLevelInfo",at=@At(value="INVOKE",target="Lnet/minecraft/world/clock/ServerClockManager;createFullSyncPacket()Lnet/minecraft/network/protocol/game/ClientboundSetTimePacket;"))
        private ClientboundSetTimePacket nexus$clock(ServerClockManager original,@Local(argsOnly=true)ServerLevel level){return level.clockManager().createFullSyncPacket();}
    }
    @Mixin(ServerLevel.class) public static abstract class Sleep {
        @Redirect(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/clock/ServerClockManager;moveToTimeMarker(Lnet/minecraft/core/Holder;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/clock/ServerClockManager$MoveResult;"))
        private ServerClockManager.MoveResult nexus$sleep(ServerClockManager original,Holder<WorldClock> clock,ResourceKey<ClockTimeMarker> marker){return ((ServerLevel)(Object)this).clockManager().moveToTimeMarker(clock,marker);}
    }
}
