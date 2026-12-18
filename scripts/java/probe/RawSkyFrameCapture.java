package dev.govnoshevanie2.probe;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.Minecraft;

/** Agent diagnostic: Screenshot.grab deliberately replaces the texture alpha with 255. */
public final class RawSkyFrameCapture {
    private RawSkyFrameCapture() {}

    public static void capture(GpuTexture texture, String name) {
        int width=texture.getWidth(0),height=texture.getHeight(0);
        if(texture.getFormat().blockSize()!=4)throw new IllegalStateException("Expected four-byte sky target");
        var buffer=RenderSystem.getDevice().createBuffer(()->"Sky RGBA probe",
                GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,(long)width*height*4);
        var output=Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve(name+".png");
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{
            try(buffer;var mapped=buffer.map(true,false);var image=new NativeImage(width,height,false)){
                var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
                // Native GPU readback is bottom-up RGBA, matching Screenshot without its alpha OR.
                for(int y=0;y<height;y++)for(int x=0;x<width;x++)
                    image.setPixelABGR(x,height-y-1,data.getInt((y*width+x)*4));
                java.nio.file.Files.createDirectories(output.getParent());
                image.writeToFile(output);
            }catch(Exception failure){throw new RuntimeException("Sky raw capture failed: "+output,failure);}
        },0);
    }
}
