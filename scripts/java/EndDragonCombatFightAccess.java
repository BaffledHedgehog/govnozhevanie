package dev.govnoshevanie2.endprobe.mixin;

import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EnderDragonFight.class)
public interface EndDragonCombatFightAccess {
    @Invoker("createNewDragon")
    EnderDragon gv2$createNativeFightDragon();
}
