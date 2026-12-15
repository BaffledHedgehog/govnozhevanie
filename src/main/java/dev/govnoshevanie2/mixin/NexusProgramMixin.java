package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.NexusPrograms;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.effects.RunFunction;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(RunFunction.class)
public abstract class NexusProgramMixin {
    @Inject(method="apply",at=@At("HEAD"),cancellable=true)
    private void nexus$java(ServerLevel level,int enchantmentLevel,EnchantedItemInUse item,Entity target,Vec3 at,CallbackInfo ci){
        if(NexusPrograms.apply(((RunFunction)(Object)this).function(),level,enchantmentLevel,item,target,at))ci.cancel();
    }
}
