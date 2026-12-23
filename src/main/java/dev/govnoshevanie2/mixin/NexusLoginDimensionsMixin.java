package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.NexusWorlds;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import java.util.Set;

/** Include saved idle Nexus worlds in the client's dimension suggestion catalogue. */
@Mixin(PlayerList.class)
abstract class NexusLoginDimensionsMixin {
    @Shadow @Final private MinecraftServer server;

    @ModifyExpressionValue(method="placeNewPlayer",at=@At(value="INVOKE",
            target="Lnet/minecraft/server/MinecraftServer;levelKeys()Ljava/util/Set;"))
    private Set<ResourceKey<Level>> nexus$knownDimensions(Set<ResourceKey<Level>> loaded) {
        return NexusWorlds.dimensionKeys(server,loaded);
    }
}
