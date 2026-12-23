package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RecipeBookCraftability;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public final class RecipeBookCraftabilityMixin {
    @Mixin(ServerPlayer.class)
    public static abstract class Menus {
        @Inject(method = "initMenu", at = @At("TAIL"))
        private void gv2$watchRecipeInputs(AbstractContainerMenu menu, CallbackInfo ci) {
            RecipeBookCraftability.watch((ServerPlayer)(Object)this, menu);
        }
        @Inject(method = "doCloseContainer", at = @At("TAIL"))
        private void gv2$restoreRecipeInputs(CallbackInfo ci) {
            RecipeBookCraftability.dirty((ServerPlayer)(Object)this);
        }
    }
    @Mixin(ServerCommonPacketListenerImpl.class)
    public static abstract class Packets {
        @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
                at = @At("HEAD"), argsOnly = true)
        private Packet<?> gv2$recipeAvailability(Packet<?> packet) {
            return packet instanceof ClientboundRecipeBookAddPacket recipes
                    && (Object)this instanceof ServerGamePacketListenerImpl connection
                    ? RecipeBookCraftability.forPlayer(connection.player, recipes) : packet;
        }
    }
}
