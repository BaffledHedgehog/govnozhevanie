package dev.govnoshevanie2.fixture;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(Projectile.class)
public interface ArtifactProjectileAccess {
    @Invoker("hitTargetOrDeflectSelf") ProjectileDeflection gv2$hit(HitResult result);
}
