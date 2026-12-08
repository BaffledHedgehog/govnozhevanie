package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ExperienceOrbMerge;
import dev.govnoshevanie2.ExperienceOrbMergeAccess;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import com.llamalad7.mixinextras.sugar.Local;
import org.objectweb.asm.Opcodes;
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

    @ModifyArg(method = "playerTouch", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/ExperienceOrb;repairPlayerItems(Lnet/minecraft/server/level/ServerPlayer;I)I"), index = 1)
    private int govnoshevanie2$takeCountedExperience(int value) {
        return ExperienceOrbMerge.pickupExperience((ExperienceOrb) (Object) this, value);
    }

    @Inject(method = "tryMergeToExisting", at = @At(value = "FIELD", target =
            "Lnet/minecraft/world/entity/ExperienceOrb;count:I", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private static void govnoshevanie2$compactSpawnMerge(ServerLevel level, Vec3 pos, int value,
            CallbackInfoReturnable<Boolean> result, @Local ExperienceOrb target) {
        ExperienceOrbMerge.compact(target);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void govnoshevanie2$compactLegacyCount(CallbackInfo callback) {
        ExperienceOrbMerge.compact((ExperienceOrb) (Object) this);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void govnoshevanie2$saveWideValue(ValueOutput output, CallbackInfo callback) {
        int value = ((ExperienceOrb) (Object) this).getValue();
        if (value > Short.MAX_VALUE) output.putInt("gv2_xp_value", value);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void govnoshevanie2$loadWideValue(ValueInput input, CallbackInfo callback) {
        int value = input.getIntOr("gv2_xp_value", 0);
        if (value > 0) govnoshevanie2$setValue(value);
        ExperienceOrbMerge.compact((ExperienceOrb) (Object) this);
    }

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
