import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import org.lwjgl.util.shaderc.*;
import static org.lwjgl.util.shaderc.Shaderc.*;
import org.lwjgl.system.MemoryUtil;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Compiles the changed shader variants with the pinned client shaderc library, without opening a game. */
public final class NativeShaderCompile {
    static void compile(String name,String code,ShaderType type,Set<String> flags,ShaderSource source) {
        long compiler=shaderc_compiler_initialize(),options=shaderc_compile_options_initialize();
        try(var resolve=ShadercIncludeResolve.create((user,request,kind,parent,depth)->source.getInclude(Identifier.parse(MemoryUtil.memUTF8(request))).includeResultPtr());
            var release=ShadercIncludeResultRelease.create((user,ptr)->{})) {
            // Same target/options as 26.3 GlslCompiler, without requiring a GPU device.
            shaderc_compile_options_set_target_env(options,shaderc_target_env_vulkan,4202496);
            shaderc_compile_options_set_auto_bind_uniforms(options,true);
            shaderc_compile_options_set_preserve_bindings(options,false);
            shaderc_compile_options_add_macro_definition(options,"RENDERPEARL_DEPTH_IS_ZERO_TO_ONE","");
            shaderc_compile_options_add_macro_definition(options,"RENDERPEARL_INSTANCE_INDEX_INCLUDES_BASE_INSTANCE","");
            for(String flag:flags) shaderc_compile_options_add_macro_definition(options,flag,"");
            if(flags.contains("OIT")) {
                shaderc_compile_options_add_macro_definition(options,"OIT_COEFF_COUNT","8");
                shaderc_compile_options_add_macro_definition(options,"OIT_WAVELET_RANK","3");
            }
            shaderc_compile_options_set_include_callbacks(options,resolve,release,0);
            long result=shaderc_compile_into_spv(compiler,code,type==ShaderType.VERTEX?shaderc_glsl_vertex_shader:shaderc_glsl_fragment_shader,name,"main",options);
            try {
                if(shaderc_result_get_compilation_status(result)!=shaderc_compilation_status_success)
                    throw new IllegalStateException(shaderc_result_get_error_message(result));
            } finally { shaderc_result_release(result); }
        } finally { shaderc_compile_options_release(options);shaderc_compiler_release(compiler); }
    }
    public static void main(String[] args) throws Exception {
        Path assets=Path.of(args[0]);
        Map<Identifier,ShaderSource.CachedIncludeSource> includes=new HashMap<>();
        try (ShaderSource source=new ShaderSource() {
                 String read(Identifier id,String path) {
                     String resource="assets/"+id.getNamespace()+"/shaders/"+path;
                     try {
                         Path local=assets.resolve(id.getNamespace()).resolve("shaders").resolve(path);
                         if(Files.exists(local)) return Files.readString(local);
                         try(var stream=NativeShaderCompile.class.getClassLoader().getResourceAsStream(resource)) {
                             if(stream==null) throw new IllegalArgumentException("Missing "+resource);
                             return new String(stream.readAllBytes(),StandardCharsets.UTF_8);
                         }
                     } catch(java.io.IOException e) { throw new RuntimeException(e); }
                 }
                 public String getShader(Identifier id,ShaderType type) { return read(id,id.getPath()+(type==ShaderType.VERTEX?".vsh":".fsh")); }
                 public CachedIncludeSource getInclude(Identifier id) {
                     return includes.computeIfAbsent(id,key->CachedIncludeSource.create(key,read(key,"include/"+key.getPath())));
                 }
                 public void close() { includes.values().forEach(CachedIncludeSource::close); }
             }) {
            int count=0;
            for(String name: new String[]{"govnoshevanie2:post/phantom_state","govnoshevanie2:post/phantom_sky"}) {
                Identifier id=Identifier.parse(name);
                compile(name,source.getShader(id,ShaderType.FRAGMENT),ShaderType.FRAGMENT,Set.of(),source); count++;
            }
            for(Set<String> flags:java.util.List.of(Set.<String>of(),Set.of("IS_SEE_THROUGH"),Set.of("IS_GUI"),Set.of("OIT","OIT_ACCUMULATE"),Set.of("OIT","OIT_ALPHA_ONLY","OIT_DEPTH_BOUNDS"))) {
                for(ShaderType type:ShaderType.values()) {
                    Identifier id=Identifier.parse("minecraft:core/text");
                    compile(id.toString(),source.getShader(id,type),type,flags,source); count++;
                }
            }
            System.out.println("NATIVE_SHADER_COMPILE PASS variants="+count);
        }
    }
}
