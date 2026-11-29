package dev.govnoshevanie2.clientprobe.mixin;
import dev.govnoshevanie2.MachineToolsClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(LevelRenderer.class)
abstract class MachineOutlineCapture {
    @Inject(method="executeOutline",at=@At("TAIL"))
    private void gv2$capture(CallbackInfo callback){
        if(!MachineToolsClientProbe.captureRawOutline)return;MachineToolsClientProbe.captureRawOutline=false;
        var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,"machines-outline-raw.png",((MachineRenderAccess)(Object)this).gv2$outline(),1,c->{});
    }
}
