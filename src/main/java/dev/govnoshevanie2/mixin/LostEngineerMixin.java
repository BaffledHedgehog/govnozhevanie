package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.LostEngineer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Villager.class)
abstract class LostEngineerMixin {
    @Inject(method="updateTrades",at=@At("HEAD"),cancellable=true)
    private void gv2$trades(ServerLevel level,CallbackInfo ci){var self=(Villager)(Object)this;if(LostEngineer.isEngineer(self)){LostEngineer.addLevel(self,level);ci.cancel();}}
    @ModifyVariable(method="setVillagerData",at=@At("HEAD"),argsOnly=true)
    private VillagerData gv2$profession(VillagerData data){var self=(Villager)(Object)this;return LostEngineer.isEngineer(self)?data.withProfession(self.registryAccess(),VillagerProfession.TOOLSMITH):data;}
    @Inject(method="customServerAiStep",at=@At("TAIL"))
    private void gv2$restock(ServerLevel level,CallbackInfo ci){var self=(Villager)(Object)this;if(LostEngineer.isEngineer(self))LostEngineer.tick(self,level);}
}
