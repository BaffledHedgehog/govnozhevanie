package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PolymerPackTrafficLimiter;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.FullHttpRequest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shapes only channels already classified by Polymer as HTTP resource-pack requests. */
@Pseudo
@Mixin(targets = "eu.pb4.polymer.autohost.impl.netty.CustomHttpServerHandler", remap = false)
public abstract class PolymerAutoHostTrafficMixin {
    @Inject(
            method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lio/netty/handler/codec/http/FullHttpRequest;)V",
            at = @At("HEAD"),
            remap = false)
    private void govnoshevanie2$limitPackTraffic(ChannelHandlerContext context, FullHttpRequest request,
                                                  CallbackInfo ci) {
        PolymerPackTrafficLimiter.install(context);
    }
}
