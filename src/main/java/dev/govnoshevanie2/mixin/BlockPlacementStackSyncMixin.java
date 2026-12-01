package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.TexturedBlockItem;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Confirm unconsumed custom blocks when client prediction tried to place one. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class BlockPlacementStackSyncMixin {
    @WrapOperation(method = "handleUseItemOn", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/level/ServerPlayerGameMode;useItemOn(Lnet/minecraft/server/level/ServerPlayer;"
                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)"
                    + "Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult gv2$confirmUnconsumedBlock(ServerPlayerGameMode gameMode, ServerPlayer player,
            Level level, ItemStack stack, InteractionHand hand, BlockHitResult hit,
            Operation<InteractionResult> original) {
        var item = stack.getItem();
        int count = stack.getCount();
        boolean predictedCube = item instanceof TexturedBlockItem && !player.isCreative();
        InteractionResult result = original.call(gameMode, player, level, stack, hand, hit);
        var current = player.getItemInHand(hand);
        // Successful consumption already changes the normal remote-slot cache.
        // On rejection it stays unchanged, although the client may have shrunk it.
        if (predictedCube && current.is(item) && current.getCount() == count) {
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : Inventory.SLOT_OFFHAND;
            player.connection.send(new ClientboundSetPlayerInventoryPacket(slot, current.copy()));
        }
        return result;
    }
}
