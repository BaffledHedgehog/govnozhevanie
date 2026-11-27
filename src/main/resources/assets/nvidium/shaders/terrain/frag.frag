#version 460
#extension GL_ARB_shading_language_include : enable
#pragma optionNV(unroll all)
#define UNROLL_LOOP
#extension GL_NV_gpu_shader5 : require
#extension GL_NV_bindless_texture : require
#extension GL_NV_shader_buffer_load : require
#ifdef USE_NV_FRAGMENT_SHADER_BARYCENTRIC
#extension GL_NV_fragment_shader_barycentric : require
#endif
layout(binding = 0) uniform sampler2D tex_diffuse;
#ifndef OIT_ALPHA_ONLY
layout(binding = 1) uniform sampler2D tex_light;
layout(location = 0) out vec4 fragColor;
#endif
#import <nvidium:occlusion/scene.glsl>
#import <nvidium:terrain/vertex_format/vertex_format.glsl>
#import <minecraft:include/texture_sampling.glsl>
// NV_gpu_shader5 adds double overloads. Native OIT mixes an integer zero with
// floats; typed wrappers disambiguate it without replacing the native OIT code.
float gv2_oit_clamp(float value, float low, float high) { return clamp(value, low, high); }
int gv2_oit_clamp(int value, int low, int high) { return clamp(value, low, high); }
#define clamp gv2_oit_clamp
#import <minecraft:include/oit.glsl>
#undef clamp
#import <govnoshevanie2:include/scope_spiral.glsl>
#ifdef RENDER_FOG
#define USE_FOG
#import <sodium:include/fog.glsl>
#endif
#ifndef USE_NV_FRAGMENT_SHADER_BARYCENTRIC
layout(location = 1) in Interpolants {
    #ifdef RENDER_FOG
    vec2 v_FragDistance;
    #endif
    vec2 uv;
    vec3 v_colour;
};
#endif
Vertex V0;
Vertex Vp;
Vertex V2;
#ifdef USE_NV_FRAGMENT_SHADER_BARYCENTRIC
void computeOutputColour(inout vec3 color) {
    color *= gl_BaryCoordNV.x * computeMultiplier(V0) + gl_BaryCoordNV.y * computeMultiplier(Vp) + gl_BaryCoordNV.z * computeMultiplier(V2);
}
#endif
#ifdef RENDER_FOG
void applyFog(inout vec4 color, vec4 fogColor) {
    #ifdef USE_NV_FRAGMENT_SHADER_BARYCENTRIC
    vec4 clip = MVPInv * vec4(gl_FragCoord.xy / screenSize - 1.0, gl_FragCoord.z, 1.0);
    color = _linearFog(color, getFragDistance(clip.xyz / clip.w), fogColor, environmentFog, renderFog, 1.0);
    #else
    color = _linearFog(color, v_FragDistance, fogColor, environmentFog, renderFog, 1.0);
    #endif
}
#endif
void main() {
    #ifdef USE_NV_FRAGMENT_SHADER_BARYCENTRIC
    uint quadId = uint(gl_PrimitiveID) >> 1;
    uvec3 indices = (uint(gl_PrimitiveID) & 1u) == 0u ? uvec3(0, 1, 2) : uvec3(2, 3, 0);
    V0 = terrainData[(quadId << 2) + indices.x]; Vp = terrainData[(quadId << 2) + indices.y]; V2 = terrainData[(quadId << 2) + indices.z];
    float halfShift = (1.0 / TEXTURE_MAX_SCALE) / 2.0;
    vec2 uv0 = decodeVertexUV(V0), uvp = decodeVertexUV(Vp), uv2 = decodeVertexUV(V2), uvRaw = gl_BaryCoordNV.x * uv0 + gl_BaryCoordNV.y * uvp + gl_BaryCoordNV.z * uv2;
    vec2 uv = clamp(uvRaw, min(min(uv0, uv2), uvp) + halfShift, max(max(uv0, uv2), uvp) - halfShift);
    #endif
    bool reactingOre = int(round(texture(tex_diffuse, uv).a * 255.0)) == 251;
    vec4 color = useRGSS() ? sampleRGSS(tex_diffuse, uv, texelSize) : sampleNearest(tex_diffuse, uv, texelSize);
    #ifdef USE_NV_FRAGMENT_SHADER_BARYCENTRIC
    computeOutputColour(color.rgb);
    #else
    color.rgb *= v_colour;
    #endif
    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) discard;
    #endif
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
        #ifdef OIT_ACCUMULATE
        color = sampleColorForAccumulation(color);
        vec4 fogColor = vec4(fogColour.rgb * color.a, fogColour.a);
        #else
        vec4 fogColor = fogColour;
        #endif
        #ifdef RENDER_FOG
        applyFog(color, fogColor);
        #endif
    fragColor = color;
    if (reactingOre) {
        float scopeTime = float(frameId) * (6.28318530718 / (256.0 * 1200.0 * 2.6));
        fragColor.rgb = mix(fragColor.rgb, vec3(0.88, 0.42, 1.0), scope_spiral(gl_FragCoord.xy, screenSize * 2.0, scopeTime));
    }
    #endif
}
