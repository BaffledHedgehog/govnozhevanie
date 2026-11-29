package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.MendingExperience;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(ExperienceOrb.class)
abstract class MendingExperienceMixin {
    @Inject(method="repairPlayerItems",at=@At("HEAD"),cancellable=true)
    private void gv2$repair(ServerPlayer player,int xp,CallbackInfoReturnable<Integer> result){result.setReturnValue(MendingExperience.repair(player,xp));}
}
