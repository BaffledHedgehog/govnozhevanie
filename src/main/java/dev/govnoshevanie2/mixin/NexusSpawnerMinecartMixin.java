package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusSpawnerAccess;
import net.minecraft.world.entity.vehicle.minecart.MinecartSpawner;
import net.minecraft.world.level.BaseSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Host identity exists before either generated configuration or native NBT load. */
@Mixin(MinecartSpawner.class)
abstract class NexusSpawnerMinecartMixin {
    @Shadow public abstract BaseSpawner getSpawner();
    @Inject(method="<init>",at=@At("TAIL"))
    private void gv2$spawnerHost(CallbackInfo ci){((NexusSpawnerAccess)getSpawner()).gv2$setMinecart();}
}
