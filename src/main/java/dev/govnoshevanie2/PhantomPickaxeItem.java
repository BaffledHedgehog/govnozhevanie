package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;

/** LIGHT's held-item outline permits native held mining of a collision-free, packet-only target. */
public final class PhantomPickaxeItem extends SimplePolymerItem {
    PhantomPickaxeItem(Properties properties){
        super(properties.durability(67).enchantable(15)
                .component(DataComponents.TOOL,new Tool(List.of(),2,0,false)),Items.LIGHT,true);
    }
    @Override public boolean canDestroyBlock(ItemStack stack,BlockState state,Level level,BlockPos pos,LivingEntity entity){return false;}
    @Override public InteractionResult useOn(UseOnContext context){
        if(context.getPlayer() instanceof ServerPlayer player){
            PhantomMining.restore(player,context.getClickedPos().relative(context.getClickedFace()));
            player.inventoryMenu.sendAllDataToRemote();
        }
        return InteractionResult.FAIL;
    }
}
