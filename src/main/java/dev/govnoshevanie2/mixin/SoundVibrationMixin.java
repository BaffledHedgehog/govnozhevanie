package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SoundVibrations;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class SoundVibrationMixin {
    @Inject(method="playSeededSound(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",at=@At("TAIL"))
    private void gv2$positionSound(Entity excluded,double x,double y,double z,Holder<SoundEvent> sound,SoundSource category,float volume,float pitch,long seed,CallbackInfo ci){
        if(SoundVibrations.audible(sound.value(),volume))
            SoundVibrations.at((ServerLevel)(Object)this,new Vec3(x,y,z),null,sound.value(),volume);
    }
    @Inject(method="playSeededSound(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",at=@At("TAIL"))
    private void gv2$entitySound(Entity excluded,Entity source,Holder<SoundEvent> sound,SoundSource category,float volume,float pitch,long seed,CallbackInfo ci){
        SoundVibrations.at((ServerLevel)(Object)this,source.position(),source,sound.value(),volume);
    }
}
