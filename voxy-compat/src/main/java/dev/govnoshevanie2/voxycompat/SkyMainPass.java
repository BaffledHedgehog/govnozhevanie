package dev.govnoshevanie2.voxycompat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import org.lwjgl.PointerBuffer;
import java.nio.*;
import java.util.*;
import java.util.function.Supplier;

/** Explicit native API delegation lets the main pass resume after an opaque-color copy boundary. */
public final class SkyMainPass implements RenderPass {
    private RenderPass pass;
    private final RenderTarget main;
    private boolean captured,closed;
    public SkyMainPass(RenderPass pass,RenderTarget main){this.pass=pass;this.main=main;}
    /** Terrain extensions may require RenderPearl's concrete frontend pass. */
    public RenderPass terrainPass(){return pass;}
    public void finishOpaque() {
        if(captured||closed)return;
        captured=true;pass.close();
        SkyOpaqueBridge.capture(main);
        pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Govnoshevanie2 resumed main",
                main.getColorTextureView(),Optional.empty(),main.getDepthTextureView(),OptionalDouble.empty());
        RenderSystem.bindDefaultUniforms(pass);
    }
    @Override public void close(){if(!closed){closed=true;pass.close();}}
    @Override public void pushDebugGroup(Supplier<String> name){pass.pushDebugGroup(name);}
    @Override public void popDebugGroup(){pass.popDebugGroup();}
    @Override public void writeTimestamp(GpuQueryPool pool,int index){pass.writeTimestamp(pool,index);}
    @Override public void setPipeline(CompiledRenderPipeline pipeline){pass.setPipeline(pipeline);}
    @Override public void setUniform(String name,GpuTextureView texture,GpuSampler sampler){pass.setUniform(name,texture,sampler);}
    @Override public void setUniform(String name,GpuBuffer buffer){pass.setUniform(name,buffer);}
    @Override public void setUniform(String name,GpuBufferSlice buffer){pass.setUniform(name,buffer);}
    @Override public void pushConstants(ByteBuffer data){pass.pushConstants(data);}
    @Override public void enableScissor(int x,int y,int width,int height){pass.enableScissor(x,y,width,height);}
    @Override public void disableScissor(){pass.disableScissor();}
    @Override public void setVertexBuffer(int index,GpuBufferSlice buffer){pass.setVertexBuffer(index,buffer);}
    @Override public void setIndexBuffer(GpuBuffer buffer,IndexType type){pass.setIndexBuffer(buffer,type);}
    @Override public void drawIndexed(int a,int b,int c,int d,int e){pass.drawIndexed(a,b,c,d,e);}
    @Override public void multiDrawIndexed(IntBuffer draws,int a,int b,int c){pass.multiDrawIndexed(draws,a,b,c);}
    @Override public void multiDrawIndexed(PointerBuffer indices,IntBuffer counts,IntBuffer bases,int count){pass.multiDrawIndexed(indices,counts,bases,count);}
    @Override public void drawIndexedIndirect(GpuBufferSlice buffer,int count){pass.drawIndexedIndirect(buffer,count);}
    @Override public <T> void drawMultipleIndexed(Collection<RenderPass.Draw<T>> draws,GpuBuffer indices,IndexType type,Collection<String> uniforms,T data){pass.drawMultipleIndexed(draws,indices,type,uniforms,data);}
    @Override public void draw(int a,int b,int c,int d){pass.draw(a,b,c,d);}
    @Override public void multiDraw(IntBuffer draws,int a,int b,int c){pass.multiDraw(draws,a,b,c);}
    @Override public void multiDraw(IntBuffer starts,IntBuffer counts,int count){pass.multiDraw(starts,counts,count);}
    @Override public void drawIndirect(GpuBufferSlice buffer,int count){pass.drawIndirect(buffer,count);}
}
