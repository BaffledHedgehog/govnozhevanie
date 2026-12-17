package dev.govnoshevanie2.probe;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(LivingEntity.class)
public interface NexusRelicValidationEquipmentAccess {
    @Invoker("detectEquipmentUpdates") void gv2$updateEquipment();
}
