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
#import <govnoshevanie2:include/laser_material.glsl>
// NV_gpu_shader5 adds double overloads. Native OIT mixes an integer zero with
// floats; typed wrappers disambiguate it without replacing the native OIT code.
float gv2_oit_clamp(float value, float low, float high) { return clamp(value, low, high); }
int gv2_oit_clamp(int value, int low, int high) { return clamp(value, low, high); }
#define clamp gv2_oit_clamp
#import <minecraft:include/oit.glsl>
#undef clamp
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
    vec4 color = useRGSS() ? sampleRGSS(tex_diffuse, uv, texelSize) : sampleNearest(tex_diffuse, uv, texelSize);
    ivec3 materialMarker = ivec3(round(color.rgb * 255.0));
    bool daySkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(231, 17, 193)), ivec3(1)));
    bool nightSkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(17, 231, 193)), ivec3(1)));
    bool endSkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(193, 17, 231)), ivec3(1)));
    bool currentSkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(227, 17, 193)), ivec3(1)));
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
    #ifndef OIT_ACCUMULATE
    fragColor = laser_unmark_ordinary_color(fragColor);
    vec2 faceUv = fract(uv / texelSize / 16.0);
    if (daySkyMarker) fragColor = vec4(229.0 / 255.0, faceUv, 253.0 / 255.0);
    else if (nightSkyMarker) fragColor = vec4(230.0 / 255.0, faceUv, 253.0 / 255.0);
    else if (endSkyMarker) fragColor = vec4(228.0 / 255.0, faceUv, 253.0 / 255.0);
    else if (currentSkyMarker) fragColor = vec4(227.0 / 255.0, faceUv, 253.0 / 255.0);
    #endif
    #endif
}
