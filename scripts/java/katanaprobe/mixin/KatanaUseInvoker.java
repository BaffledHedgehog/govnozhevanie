package dev.govnoshevanie2.katanaprobe.mixin;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(Minecraft.class)
public interface KatanaUseInvoker { @Invoker("startUseItem") void gv2$use(); }
