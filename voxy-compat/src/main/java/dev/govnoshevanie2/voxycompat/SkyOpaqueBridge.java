package dev.govnoshevanie2.voxycompat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.GpuFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import java.util.Optional;

/** One reusable opaque-color copy; a color-only pass clears its legacy sky carriers. */
public final class SkyOpaqueBridge {
    public static final Identifier INCLUDE=Identifier.fromNamespaceAndPath("govnoshevanie2","shaders/include/sky_compat.glsl");
    public static final Identifier POST=Identifier.fromNamespaceAndPath("govnoshevanie2","post/phantom_sky");
    public static final String ENABLED_INCLUDE="#define GV2_SKY_COMPAT\n#define GV2_SKY_NATIVE_CLOUDS\n";
    private static final RenderPipeline MASK=RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("govnoshevanie2-voxy-compat","sky_carrier_mask"))
            .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("govnoshevanie2-voxy-compat","core/sky_carrier_mask"))
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("SkyOpaqueSampler",UniformType.COMBINED_IMAGE_SAMPLER).build())
            .withColorTargetState(new ColorTargetState(Optional.empty(),GpuFormat.RGBA8_UNORM,ColorTargetState.WRITE_ALL))
            .withDepthStencilState(Optional.empty()).withCull(false).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).build();
    private static GpuTexture opaque;
    private static GpuTextureView view;
    private SkyOpaqueBridge() {}
    public static boolean active() {
        return Minecraft.getInstance().getResourceManager().getResource(INCLUDE).isPresent();
    }
    public static boolean include(Identifier id) {
        return id.getNamespace().equals("govnoshevanie2")&&id.getPath().endsWith("sky_compat.glsl");
    }
    public static void capture(RenderTarget main) {
        var source=main.getColorTexture();if(source==null)return;
        int width=source.getWidth(0),height=source.getHeight(0);
        if(opaque==null||opaque.isClosed()||opaque.getWidth(0)!=width||opaque.getHeight(0)!=height||opaque.getFormat()!=source.getFormat()){
            close();
            var device=RenderSystem.getDevice();
            opaque=device.createTexture("Govnoshevanie2 opaque sky color",GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_TEXTURE_BINDING,
                    source.getFormat(),width,height,1,1);
            view=device.createTextureView(opaque);
        }
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(source,opaque,0,0,0,0,0,width,height);
        // No depth attachment, depth test or depth writes: the real scene depth is untouched.
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Govnoshevanie2 sky carrier mask",main.getColorTextureView(),Optional.empty())){
            pass.setPipeline(RenderSystem.getCompiledPipeline(MASK));
            pass.setUniform("SkyOpaqueSampler",view,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3,1,0,0);
        }
    }
    public static GpuTextureView view() {
        return view!=null?view:Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTextureView();
    }
    public static void close() {
        if(view!=null){view.close();view=null;}
        if(opaque!=null){opaque.close();opaque=null;}
        SkyCloudSettings.close();
    }
}
