package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.NexusArtifactProjectiles;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(LargeFireball.class)
public abstract class NexusArtifactFireballMixin {
    @Inject(method="onHit",at=@At("HEAD"),cancellable=true)
    private void gv2$artifactImpact(HitResult hit,CallbackInfo ci){if(NexusArtifactProjectiles.impact((LargeFireball)(Object)this,hit.getLocation()))ci.cancel();}
}
