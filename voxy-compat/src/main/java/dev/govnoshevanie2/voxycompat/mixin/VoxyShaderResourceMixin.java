package dev.govnoshevanie2.voxycompat.mixin;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import dev.govnoshevanie2.voxycompat.VoxyCompatResources;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;

/** Routes Voxy 0.2.20-beta shader reads through the active Minecraft resource packs. */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.gl.shader.ShaderLoader$ShaderLoadingParser", remap = false)
abstract class VoxyShaderResourceMixin {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String QUADS_FRAGMENT = "voxy:lod/gl46/quads.frag";
    private static final String DEPTH_BLIT_FRAGMENT = "voxy:post/blit_texture_depth_cutout.frag";
    private static final String SSAO_COMPUTE = "voxy:post/ssao.comp";
    private static final String COMPUTE_COLOUR = "vec4 computeColour(vec2 texturePos, vec4 colour) {";
    private static final String SKY_IMPORT = "#import <govnoshevanie2:voxy/sky_lod.glsl>";
    private static final String COLOUR_OUTPUT = "out vec4 colour;";
    private static final String SKY_OUTPUT = "layout(location = 0, index = 0) out vec4 colour;"
            + "\nlayout(location = 0, index = 1) out vec4 govnoshevanie2Blend;";
    private static final Identifier SKY_ADAPTER = Identifier.fromNamespaceAndPath(
            "govnoshevanie2", "shaders/voxy/sky_lod.glsl");

    @Redirect(
            method = "loadShaderAsset(Lnet/minecraft/resources/Identifier;)Ljava/lang/String;",
            at = @At(value = "INVOKE",
                    target = "Ljava/lang/Class;getResourceAsStream(Ljava/lang/String;)Ljava/io/InputStream;",
                    remap = false),
            remap = false)
    private static InputStream govnoshevanie2$readFromResourcePacks(Class<?> owner, String classpathPath) {
        Identifier id = parseShaderResourcePath(classpathPath);
        if (id != null) {
            ResourceManager resources = Minecraft.getInstance().getResourceManager();
            Optional<Resource> resource = resources.getResource(id);
            if (resource.isPresent()) {
                try {
                    return resource.get().open();
                } catch (IOException error) {
                    throw new UncheckedIOException("Could not open Voxy shader resource " + id, error);
                }
            }
        }
        return owner.getResourceAsStream(classpathPath);
    }

    @Inject(
            method = "loadShaderAsset(Lnet/minecraft/resources/Identifier;)Ljava/lang/String;",
            at = @At("RETURN"),
            cancellable = true,
            remap = false)
    private static void govnoshevanie2$patchSkyMarker(Identifier id,
                                                       CallbackInfoReturnable<String> callback) {
        String identifier = id.toString();
        if (!QUADS_FRAGMENT.equals(identifier) && !DEPTH_BLIT_FRAGMENT.equals(identifier)
                && !SSAO_COMPUTE.equals(identifier)) return;
        if (DEPTH_BLIT_FRAGMENT.equals(identifier)) {
            VoxyCompatResources.beginPipelineConstruction();
        }
        String source = callback.getReturnValue();
        if (source == null) return;
        // The adapter belongs to the server resource pack. Without it, leave Voxy's
        // installed shader byte-for-byte unchanged and avoid a missing import.
        if (Minecraft.getInstance().getResourceManager().getResource(SKY_ADAPTER).isEmpty()) return;
        if (source.contains(SKY_IMPORT)) {
            if (DEPTH_BLIT_FRAGMENT.equals(identifier)
                    && source.contains(SKY_OUTPUT)
                    && source.contains("govnoshevanie2_voxySceneTag(colour)")) {
                VoxyCompatResources.recordFinalBlitPatch();
            }
            return;
        }
        String patched;
        if (QUADS_FRAGMENT.equals(identifier)) {
            if (!VoxyCompatResources.finalBlitSupported() || !source.contains(COMPUTE_COLOUR)) {
                LOGGER.warn("Voxy LOD fragment shader did not match the supported 0.2.20 anchor; leaving it unchanged");
                return;
            }
            String importAndMarker = SKY_IMPORT + "\n\n" + COMPUTE_COLOUR
                    + "\n    vec4 govnoshevanie2Sky;"
                    + "\n    if (govnoshevanie2_voxySkyColour(colour.rgb, govnoshevanie2Sky)) return govnoshevanie2Sky;";
            patched = source.replace(COMPUTE_COLOUR, importAndMarker);
        } else if (DEPTH_BLIT_FRAGMENT.equals(identifier)) {
            patched = patchFinalBlit(source);
            if (patched == null) {
                LOGGER.warn("Voxy depth blit shader did not match the supported 0.2.20 anchors; leaving it unchanged");
                return;
            }
            VoxyCompatResources.recordFinalBlitPatch();
        } else {
            patched = patchSsao(source);
            if (patched == null) {
                LOGGER.warn("Voxy SSAO shader did not match the supported 0.2.20 anchors; leaving it unchanged");
                return;
            }
        }
        callback.setReturnValue(patched);
    }

    private static String patchSsao(String source) {
        String imageOutput = "layout(binding = 0, rgba8) uniform writeonly restrict image2D colourTexOut;";
        String mainColour = "        vec4 colour = texture(colourTex, point);";
        String viewMeta = "    uint meta = uint(255.0f*texture(colourTex, view.xy).w);";
        String sampleMeta = "            uint meta = uint(255.0f*texture(colourTex, sample_uv).w);";
        if (source == null || !source.contains(imageOutput) || !source.contains(mainColour)
                || !source.contains(viewMeta) || !source.contains(sampleMeta)) return null;

        return source.replace(imageOutput, imageOutput + "\n" + SKY_IMPORT)
                .replace(viewMeta, "    vec4 viewColourMetadata = texture(colourTex, view.xy);"
                        + "\n    uint meta = uint(255.0f*viewColourMetadata.w);"
                        + "\n    if (govnoshevanie2_voxySceneTag(viewColourMetadata)) meta = 0u;")
                .replace(sampleMeta, "            vec4 neighbourColourMetadata = texture(colourTex, sample_uv);"
                        + "\n            uint meta = uint(255.0f*neighbourColourMetadata.w);"
                        + "\n            if (govnoshevanie2_voxySceneTag(neighbourColourMetadata)) meta = 0u;")
                .replace(mainColour, mainColour
                        + "\n        if (govnoshevanie2_voxySceneTag(colour)) {"
                        + "\n            imageStore(colourTexOut, ivec2(gl_GlobalInvocationID.xy), colour);"
                        + "\n            return;"
                        + "\n        }");
    }

    private static String patchFinalBlit(String source) {
        String colourRead = "    colour = texture(colourTex, UV.xy);";
        String alphaCheck = "    if (colour.a == 0.0) {\n        discard;\n    }";
        String noColourOutput = "    colour = vec4(0);";
        String colourOutputEnd = "    #endif\n    #else\n" + noColourOutput;
        if (source == null || !source.contains(COLOUR_OUTPUT) || !source.contains(colourRead)
                || !source.contains(alphaCheck) || !source.contains(colourOutputEnd)) return null;

        String sourceAndTagBypass = colourRead + "\n" + alphaCheck
                + "\n    if (govnoshevanie2_voxySceneTag(colour)) {"
                + "\n        govnoshevanie2Blend.a = 1.0;"
                + "\n        return;"
                + "\n    }";
        return source.replace(COLOUR_OUTPUT, SKY_IMPORT + "\n" + SKY_OUTPUT)
                .replace(colourRead + "\n" + alphaCheck, sourceAndTagBypass)
                .replace(colourOutputEnd, "    #endif\n    govnoshevanie2Blend = vec4(0.0, 0.0, 0.0, colour.a);\n    #else\n"
                        + noColourOutput + "\n    govnoshevanie2Blend = vec4(0.0);");
    }

    private static Identifier parseShaderResourcePath(String classpathPath) {
        if (!classpathPath.startsWith("/assets/")) return null;
        int namespaceEnd = classpathPath.indexOf('/', "/assets/".length());
        if (namespaceEnd < 0 || !classpathPath.startsWith("shaders/", namespaceEnd + 1)) return null;
        String namespace = classpathPath.substring("/assets/".length(), namespaceEnd);
        String path = classpathPath.substring(namespaceEnd + 1 + "shaders/".length());
        if (namespace.isEmpty() || path.isEmpty()) return null;
        return Identifier.fromNamespaceAndPath(namespace, "shaders/" + path);
    }
}
