package dev.govnoshevanie2;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
public final class LaserExchangerBlock extends TexturedBlock {
    public LaserExchangerBlock(Properties properties){super(properties,"laser_exchanger");}
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){
        super.setPlacedBy(level,pos,state,placer,stack);
        if(placer instanceof ServerPlayer player)LaserExchangers.placed(player,pos);
    }
}
