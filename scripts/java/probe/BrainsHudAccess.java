package dev.govnoshevanie2.probe.mixin;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(Hud.class)
public interface BrainsHudAccess {
    @Accessor("overlayMessageString") Component gv2$overlay();
}
