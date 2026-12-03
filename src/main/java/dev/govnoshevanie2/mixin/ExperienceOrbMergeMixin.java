package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ExperienceOrbMerge;
import dev.govnoshevanie2.ExperienceOrbMergeAccess;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ExperienceOrb.class)
abstract class ExperienceOrbMergeMixin implements ExperienceOrbMergeAccess {
    // Apply after ServerCore's default-order radius argument modifier.
    @ModifyArg(method = "scanForMerges", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;inflate(D)Lnet/minecraft/world/phys/AABB;"), index = 0, order = 2000)
    private double govnoshevanie2$mergeRadius(double vanillaRadius) { return 3.0; }

    @Override @Accessor("count") public abstract int govnoshevanie2$getCount();
    @Override @Accessor("count") public abstract void govnoshevanie2$setCount(int count);
    @Override @Accessor("age") public abstract int govnoshevanie2$getAge();
    @Override @Accessor("age") public abstract void govnoshevanie2$setAge(int age);
    @Override @Invoker("setValue") public abstract void govnoshevanie2$setValue(int value);

    @Inject(method = "canMerge(Lnet/minecraft/world/entity/ExperienceOrb;)Z", at = @At("RETURN"), cancellable = true)
    private void govnoshevanie2$allowExactValueMerge(ExperienceOrb other, CallbackInfoReturnable<Boolean> result) {
        result.setReturnValue(ExperienceOrbMerge.canMerge((ExperienceOrb) (Object) this, other));
    }

    @Inject(method = "merge(Lnet/minecraft/world/entity/ExperienceOrb;)V", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$mergeExactValue(ExperienceOrb other, CallbackInfo callback) {
        ExperienceOrbMerge.merge((ExperienceOrb) (Object) this, other);
        callback.cancel();
    }

    @Inject(method = "canMerge(Lnet/minecraft/world/entity/ExperienceOrb;II)Z", at = @At("RETURN"), cancellable = true)
    private static void govnoshevanie2$guardSpawnMergeCount(ExperienceOrb target, int candidateId, int value,
                                                             CallbackInfoReturnable<Boolean> result) {
        int count = ((ExperienceOrbMergeAccess) (Object) target).govnoshevanie2$getCount();
        if (count <= 0 || count == Integer.MAX_VALUE) result.setReturnValue(false);
    }
}
