package dev.govnoshevanie2.endprobe.mixin;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(DragonStrafePlayerPhase.class)
public interface EndDragonStrafeAccess {
    @Accessor("fireballCharge") void charge(int ticks);
    @Accessor("targetLocation") void targetLocation(Vec3 point);
}
