package dev.govnoshevanie2.voxycompat;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/** Fixed-size cloud snapshot shared with the phantom-sky post shader. */
public final class SkyCloudSettings {
    private static MappableRingBuffer buffers;
    private static float cameraX,cameraY,cameraZ,height;
    private static float extractedHeight,heightDelta;
    private static float projection22,projection32,range,status;
    private static int color;
    private static long gameTime;
    private static float partialTick;
    private static float cloudFogEnd;

    private SkyCloudSettings() {}

    public static void capture(LevelRenderState level,OptionsRenderState options) {
        var camera=level.cameraRenderState.pos;
        cameraX=(float)camera.x;
        cameraY=(float)camera.y;
        cameraZ=(float)camera.z;
        height=level.cloudHeight;
        extractedHeight=height;
        heightDelta=0.0f;
        range=options.cloudRange*16.0f;
        status=options.cloudStatus==CloudStatus.FANCY?2.0f:options.cloudStatus==CloudStatus.FAST?1.0f:0.0f;
        color=level.cloudColor;
        gameTime=level.gameTime;
        partialTick=level.worldPartialTicks;
        projection22=level.cameraRenderState.projectionMatrix.m22();
        projection32=level.cameraRenderState.projectionMatrix.m32();
        cloudFogEnd=level.cameraRenderState.fogData.cloudEnd;
    }

    /** Called at the native renderer entry, after call-site wrappers such as Sodium Extra. */
    public static void capturePrepared(int preparedColor,CloudStatus preparedStatus,float preparedHeight,
                                       int preparedRange,Vec3 camera,long preparedGameTime,float preparedPartialTick) {
        cameraX=(float)camera.x;
        cameraY=(float)camera.y;
        cameraZ=(float)camera.z;
        height=preparedHeight;
        heightDelta=preparedHeight-extractedHeight;
        range=preparedRange*16.0f;
        status=preparedStatus==CloudStatus.FANCY?2.0f:preparedStatus==CloudStatus.FAST?1.0f:0.0f;
        color=preparedColor;
        gameTime=preparedGameTime;
        partialTick=preparedPartialTick;
    }

    public static void bind(RenderPass pass) {
        if(buffers==null)
            buffers=new MappableRingBuffer(()->"Govnoshevanie2 native cloud settings",
                    GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_MAP_WRITE,80);
        var buffer=buffers.currentBuffer();
        try(var mapped=buffer.map(false,true)){
            var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
            // Five std140 vec4s. Absolute writes need no staging buffer/arrays.
            data.putFloat(0,cameraX).putFloat(4,cameraY).putFloat(8,cameraZ).putFloat(12,height);
            data.putFloat(16,projection22).putFloat(20,range).putFloat(24,status).putFloat(28,projection32);
            data.putFloat(32,ARGB.red(color)/255.0f).putFloat(36,ARGB.green(color)/255.0f)
                    .putFloat(40,ARGB.blue(color)/255.0f).putFloat(44,ARGB.alpha(color)/255.0f);
            // Three exact 16-bit words cover millions of years without float
            // clock drift; fractional ticks remain separate until after modulo.
            data.putFloat(48,gameTime&65535L).putFloat(52,(gameTime>>>16)&65535L)
                    .putFloat(56,(gameTime>>>32)&65535L).putFloat(60,partialTick);
            data.putFloat(64,cloudFogEnd).putFloat(68,heightDelta).putFloat(72,0.0f).putFloat(76,0.0f);
        }
        pass.setUniform("SkyCloudSettings",buffer);
    }

    /** Match CloudRenderer: fences may only be created outside a render pass. */
    public static void endFrame() { if(buffers!=null)buffers.rotate(); }

    public static void close() {
        if(buffers!=null){buffers.close();buffers=null;}
    }
}
