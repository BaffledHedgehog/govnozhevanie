package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla's legacy Fire short cannot retain long artifact ignite durations. */
@Mixin(Entity.class)
public abstract class NexusLongFirePersistenceMixin {
    @Unique private static final String GV2_LONG_FIRE="gv2_fire_ticks_int";
    @Inject(method="saveWithoutId",at=@At("RETURN"))
    private void gv2$saveLongFire(ValueOutput output,CallbackInfo ci){
        int remaining=((Entity)(Object)this).getRemainingFireTicks();
        if(remaining>Short.MAX_VALUE)output.putInt(GV2_LONG_FIRE,remaining);
        else output.discard(GV2_LONG_FIRE);
    }
    @Inject(method="load",at=@At("RETURN"))
    private void gv2$loadLongFire(ValueInput input,CallbackInfo ci){
        int remaining=input.getIntOr(GV2_LONG_FIRE,0);
        if(remaining>Short.MAX_VALUE)((Entity)(Object)this).setRemainingFireTicks(remaining);
    }
}
