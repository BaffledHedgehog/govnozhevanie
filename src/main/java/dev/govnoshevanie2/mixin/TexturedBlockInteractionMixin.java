package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.TexturedBlock;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Restore vanilla block -> air -> offhand ordering hidden by the client's note-block interaction. */
@Mixin(ServerPlayerGameMode.class)
public abstract class TexturedBlockInteractionMixin {
    @WrapMethod(method = "useItemOn")
    private InteractionResult govnoshevanie2$useOn(ServerPlayer player, Level level, ItemStack stack,
            InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
        var result = original.call(player, level, stack, hand, hit);
        if (result != InteractionResult.PASS || player.isSecondaryUseActive() || player.isSpectator()
                || !(level.getBlockState(hit.getBlockPos()).getBlock() instanceof TexturedBlock)) return result;
        if (!eu.pb4.polymer.core.api.block.PolymerBlockUtils.getPolymerBlockState(
                level.getBlockState(hit.getBlockPos()), null).is(net.minecraft.world.level.block.Blocks.NOTE_BLOCK)) return result;

        var mode = (ServerPlayerGameMode)(Object)this;
        result = govnoshevanie2$useInAir(mode, player, level, hand);
        if (result instanceof InteractionResult.Success) return result;
        if (hand != InteractionHand.MAIN_HAND) return result;

        var offhand = player.getOffhandItem();
        if (offhand.isEmpty() || !offhand.isItemEnabled(level.enabledFeatures())) return result;
        var animation = offhand.getInteractAnimation();
        // Call the original body, avoiding another run of this fallback chain.
        result = original.call(player, level, offhand, InteractionHand.OFF_HAND, hit);
        if (result == InteractionResult.PASS) {
            result = govnoshevanie2$useInAir(mode, player, level, InteractionHand.OFF_HAND);
        }
        if (result instanceof InteractionResult.Success success) {
            if (success.swingSource() != InteractionResult.SwingSource.NONE) {
                player.swing(InteractionHand.OFF_HAND, animation, true);
            }
            return new InteractionResult.Success(InteractionResult.SwingSource.NONE, success.itemContext());
        }
        return result;
    }

    @Unique
    private static InteractionResult govnoshevanie2$useInAir(ServerPlayerGameMode mode, ServerPlayer player,
            Level level, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        return stack.isEmpty() || !stack.isItemEnabled(level.enabledFeatures()) ? InteractionResult.PASS
                : mode.useItem(player, level, stack, hand);
    }
}
