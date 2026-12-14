package dev.govnoshevanie2.clientprobe.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import dev.govnoshevanie2.probe.AnvilLabelState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphicsExtractor.class)
public abstract class AnvilScreenLabelProbeMixin {
    @Inject(method="text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V",
            at=@At("HEAD"))
    private void gv2$watchCostLabel(Font font, Component text, int x, int y, int color, CallbackInfo callback) {
        if (text.getContents() instanceof TranslatableContents translated
                && translated.getKey().equals("container.repair.expensive")) {
            AnvilLabelState.markTooExpensiveRendered(text.getString());
        }
    }
}
