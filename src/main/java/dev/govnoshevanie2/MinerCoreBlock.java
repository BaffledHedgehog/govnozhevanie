package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public final class MinerCoreBlock extends TexturedBlock {
    public MinerCoreBlock(Properties properties) { this(properties, "miner_core"); }

    public MinerCoreBlock(Properties properties, String model) {
        super(properties, model);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel serverLevel && placer instanceof ServerPlayer player) {
            GameProfile profile = player.getGameProfile();
            CopperNetworks.setMinerOwner(serverLevel, pos, profile);
        }
    }
}
