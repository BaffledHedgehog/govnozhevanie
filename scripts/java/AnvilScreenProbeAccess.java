package dev.govnoshevanie2.clientprobe.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface AnvilScreenProbeAccess {
    @Accessor("leftPos") int gv2$leftPos();
    @Accessor("topPos") int gv2$topPos();
}
