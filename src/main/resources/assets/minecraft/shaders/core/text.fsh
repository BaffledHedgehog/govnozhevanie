#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) flat in int phantomGlyphToken;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)
    #ifdef OIT_ACCUMULATE
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif
    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart,
        FogRenderDistanceEnd, fogColor);
    #endif
    return color;
}

void main() {
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    gl_FragDepth = gl_FragCoord.z;
#endif
    ivec3 marker = ivec3(round(vertexColor.rgb * 255.0));
#if !defined(IS_GUI)
    bool phantomOutline = phantomGlyphToken == 2 || phantomGlyphToken == 3;
    bool phantomControl = false;
    #if defined(IS_SEE_THROUGH)
    phantomControl = phantomGlyphToken != 0
            && (marker.r == 231 || marker.r == 240 || marker.r == 244) && marker.g < 7;
    #endif
    bool phantomBody = phantomGlyphToken == 1 && (marker.r == 232 || marker.r == 233);
    bool phantomSkyData = phantomGlyphToken == 4 || phantomGlyphToken == 5 || phantomGlyphToken == 6;
    if (phantomOutline || phantomControl || phantomBody || phantomSkyData) {
        float markerDepth = gl_FragCoord.z;
        if (phantomBody) {
            uint u = uint(round(clamp(vertexColor.g, 0.0, 1.0) * 255.0));
            uint v = uint(round(clamp(vertexColor.b, 0.0, 1.0) * 255.0));
            markerDepth = uintBitsToFloat(0x33d60000u | (u << 9) | (v << 1) | (marker.r == 233 ? 1u : 0u));
        }
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(markerDepth, phantomBody ? 0.0 : 1.0);
        #else
        vec3 outlineColor = phantomGlyphToken == 3 ? vec3(234.0, 98.0, 173.0) / 255.0 : vertexColor.rgb;
        // Celestial payload lives entirely in depth. Transparent color retains
        // the native body, weather and effects already drawn in the scene.
        vec4 markerColor = phantomBody ? vec4(0.0)
                : vec4(phantomOutline ? outlineColor : vertexColor.rgb, 1.0);
        #ifdef OIT_ACCUMULATE
        markerColor = sampleColorForAccumulation(markerColor);
        #endif
        fragColor = markerColor;
        #endif
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
        if (phantomBody) gl_FragDepth = markerDepth;
#endif
        return;
    }
#endif

    #ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, texCoord0).rrrr;
    #else
    vec4 texColor = texture(Sampler0, texCoord0);
    #endif
    vec4 color = texColor * vertexColor * ColorModulator;
    if (color.a < 0.1) discard;

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
