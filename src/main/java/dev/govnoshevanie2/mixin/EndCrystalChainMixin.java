package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndCrystalChain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EndCrystal.class)
abstract class EndCrystalChainMixin {
    @Inject(method="hurtServer",at=@At("RETURN"))
    private void gv2$detonateNeighbors(ServerLevel level,DamageSource source,float amount,CallbackInfoReturnable<Boolean> ci){
        var crystal=(EndCrystal)(Object)this;
        if(ci.getReturnValueZ()&&crystal.isRemoved()&&source.is(DamageTypeTags.IS_EXPLOSION)
                &&crystal.addTag("gv2.crystal_blast_scheduled"))EndCrystalChain.add(level,crystal.position(),source);
    }
}
