package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.Machinegun;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CrossbowItem;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(CrossbowItem.class)
abstract class MachinegunAimMixin {
    @WrapMethod(method="shootProjectile")
    private void gv2$straightSequence(LivingEntity owner,Projectile projectile,int index,float speed,
                                      float inaccuracy,float angle,LivingEntity target,Operation<Void> original){
        original.call(owner,projectile,index,speed,inaccuracy,
                projectile.entityTags().contains(Machinegun.ARROW_TAG)?0f:angle,target);
    }
}
