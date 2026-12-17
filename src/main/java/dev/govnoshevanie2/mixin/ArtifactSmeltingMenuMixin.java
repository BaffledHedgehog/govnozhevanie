package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.ArtifactSmelting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(BaseContainerBlockEntity.class)
abstract class ArtifactSmeltingMenuMixin {
    @Inject(method="createMenu(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/inventory/AbstractContainerMenu;",at=@At("RETURN"))
    private void gv2$bind(int id,Inventory inventory,Player player,CallbackInfoReturnable<AbstractContainerMenu> callback){
        if(callback.getReturnValue()!=null&&(Object)this instanceof AbstractFurnaceBlockEntity furnace&&player instanceof ServerPlayer owner&&!owner.isSpectator())
            ArtifactSmelting.bind(furnace,owner);
    }
}
