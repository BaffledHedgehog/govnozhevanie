package dev.govnoshevanie2.clientprobe.mixin;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(LevelRenderer.class)
public interface MachineRenderAccess {
    @Accessor("entityOutlineTarget") RenderTarget gv2$outline();
    @Accessor("currentFrameRendersEntityOutline") boolean gv2$hasOutline();
}
