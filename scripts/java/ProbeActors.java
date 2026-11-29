package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.server.level.ServerLevel;

/** Give console-only fake actors the same Ledger identity initialization as a real login. */
final class ProbeActors {
    private ProbeActors(){}
    static FakePlayer create(ServerLevel level,GameProfile profile){
        var name=profile.name().substring(0,Math.min(16,profile.name().length()));
        var normalized=new GameProfile(profile.id(),name);
        try{
            kotlinx.coroutines.BuildersKt.<kotlin.Unit>runBlocking(kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                    (scope,continuation)->com.github.quiltservertools.ledger.database.DatabaseManager.INSTANCE.logPlayer(normalized.id(),normalized.name(),continuation));
        }catch(InterruptedException error){Thread.currentThread().interrupt();throw new IllegalStateException(error);}
        var player=FakePlayer.get(level,normalized);
        player.connection=new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
        return player;
    }
}
