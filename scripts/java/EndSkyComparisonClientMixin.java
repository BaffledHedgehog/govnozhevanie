package dev.govnoshevanie2.endskyprobe.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.ArrayList;
import java.util.List;

@Mixin(GameRenderer.class)
abstract class EndSkyComparisonClientMixin {
    private static final Identifier END_OF_FRAME = Identifier.withDefaultNamespace("end_of_frame");

    @ModifyArg(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;preparePostEffects(Ljava/util/List;)V", ordinal = 0),
            index = 0)
    private List<Identifier> gv2$skipOnlyEndOfFrame(List<Identifier> requested) {
        if (!Boolean.getBoolean("gv2.endSky.disableEndOfFrame") || !requested.contains(END_OF_FRAME)) return requested;
        var filtered = new ArrayList<>(requested);
        filtered.removeIf(END_OF_FRAME::equals);
        return filtered;
    }
}
