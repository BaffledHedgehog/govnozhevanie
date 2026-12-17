package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla already consumes one trident; charge only that thrown copy for stacked relics. */
@Mixin(TridentItem.class)
abstract class RelicTridentThrowMixin {
    @WrapOperation(method="releaseUsing",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;hurtWithoutBreaking(ILnet/minecraft/world/entity/player/Player;)V"))
    private void gv2$deferThrownWear(ItemStack stack,int amount,Player player,Operation<Void> original){
        if(NexusArtifacts.isArtifact(stack)&&stack.getCount()>1&&EnchantmentHelper.getTridentSpinAttackStrength(stack,player)<=0)return;
        original.call(stack,amount,player);
    }
    @WrapOperation(method="releaseUsing",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;consumeAndReturn(ILnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack gv2$wearThrownCopy(ItemStack stack,int amount,LivingEntity owner,Operation<ItemStack> original){
        boolean deferred=NexusArtifacts.isArtifact(stack)&&stack.getCount()>1;
        var thrown=original.call(stack,amount,owner);
        if(deferred&&owner instanceof Player player)thrown.hurtWithoutBreaking(1,player);
        return thrown;
    }
}
