package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(EnderDragonFight.class)
abstract class EnderDragonRepeatEggMixin {
    @Shadow private ServerLevel level;
    @Shadow private BlockPos origin;
    @Unique private boolean gv2$repeatMainDragonKill;
    @Unique private List<BlockPos> gv2$uncollectedEggs = List.of();

    @Inject(method = "setDragonKilled", at = @At("HEAD"))
    private void gv2$rememberRepeatKill(EnderDragon dragon, CallbackInfo ci) {
        EnderDragonFight fight = (EnderDragonFight) (Object) this;
        gv2$repeatMainDragonKill = dragon.getUUID().equals(fight.dragonUUID())
                && fight.hasPreviouslyKilledDragon() && !EndDragonMechanics.isPhantom(dragon);
        if (gv2$repeatMainDragonKill) gv2$uncollectedEggs = findPodiumEggs();
        else gv2$uncollectedEggs = List.of();
    }

    @Inject(method = "setDragonKilled", at = @At("TAIL"))
    private void gv2$placeOrDropRepeatEgg(EnderDragon dragon, CallbackInfo ci) {
        EnderDragonFight fight = (EnderDragonFight) (Object) this;
        if (!gv2$repeatMainDragonKill || !dragon.getUUID().equals(fight.dragonUUID())
                || !fight.hasPreviouslyKilledDragon()) return;

        for (BlockPos previousEgg : gv2$uncollectedEggs) {
            if (!level.getBlockState(previousEgg).is(Blocks.DRAGON_EGG)) {
                if (level.getBlockState(previousEgg).isAir()) {
                    level.setBlockAndUpdate(previousEgg, Blocks.DRAGON_EGG.defaultBlockState());
                } else {
                    dragon.spawnAtLocation(level, Items.DRAGON_EGG);
                }
            }
        }
        BlockPos target = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING,
                EnderDragonFight.getPodiumLocation(origin));
        BlockState current = level.getBlockState(target);
        if (gv2$uncollectedEggs.isEmpty() && current.isAir()) {
            level.setBlockAndUpdate(target, Blocks.DRAGON_EGG.defaultBlockState());
        } else {
            dragon.spawnAtLocation(level, Items.DRAGON_EGG);
        }
        gv2$repeatMainDragonKill = false;
        gv2$uncollectedEggs = List.of();
    }

    @Unique
    private List<BlockPos> findPodiumEggs() {
        BlockPos podium = EnderDragonFight.getPodiumLocation(origin);
        List<BlockPos> eggs = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            for (int y = level.getMinY(); y < level.getMaxY(); y++) {
                BlockPos pos = podium.offset(dx, y - podium.getY(), dz);
                if (level.getBlockState(pos).is(Blocks.DRAGON_EGG)) eggs.add(pos);
            }
        }
        return eggs;
    }
}
