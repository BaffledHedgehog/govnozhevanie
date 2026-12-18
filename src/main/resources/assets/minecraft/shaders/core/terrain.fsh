#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:texture_sampling.glsl>
#include <minecraft:oit.glsl>
#include <govnoshevanie2:laser_material.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) in float chunkVisibility;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif
    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
}

void main() {
    vec4 texel = UseRgss == 1 ? sampleRGSS(Sampler0, texCoord0, 1.0f / TextureSize)
                              : sampleNearest(Sampler0, texCoord0, 1.0f / TextureSize);
    ivec3 materialMarker = ivec3(round(texel.rgb * 255.0));
    bool daySkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(231, 17, 193)), ivec3(1)));
    bool nightSkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(17, 231, 193)), ivec3(1)));
    bool endSkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(193, 17, 231)), ivec3(1)));
    bool currentSkyMarker = all(lessThanEqual(abs(materialMarker - ivec3(227, 17, 193)), ivec3(1)));
    vec4 color = texel * vertexColor;
    #ifndef OIT_ALPHA_ONLY
    color = mix(FogColor * vec4(1, 1, 1, color.a), color, chunkVisibility);
    #endif
    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    fragColor = laser_unmark_ordinary_color(fragColor);
    // The sky uses the camera's world ray; face UVs are not part of its payload.
    // An exact RGB signature cannot match pale celestial texture/halo pixels.
    if (daySkyMarker) fragColor = vec4(229.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
    else if (nightSkyMarker) fragColor = vec4(230.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
    else if (endSkyMarker) fragColor = vec4(228.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
    else if (currentSkyMarker) fragColor = vec4(227.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
    #endif
}
