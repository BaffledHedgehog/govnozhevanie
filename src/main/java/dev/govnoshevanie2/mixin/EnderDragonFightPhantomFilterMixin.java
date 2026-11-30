package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndFightRecovery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(EnderDragonFight.class)
public abstract class EnderDragonFightPhantomFilterMixin {
    @Redirect(method = "findOrCreateDragon", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getDragons()Ljava/util/List;"))
    private List<EnderDragon> govnoshevanie2$excludePhantomDragons(ServerLevel level) {
        return EndFightRecovery.nonPhantomCandidates(level.getDragons());
    }
}
