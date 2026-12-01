#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef GLINT
#include <minecraft:globals.glsl>
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>
#include <govnoshevanie2:laser_material.glsl>

uniform sampler2D Sampler0;

const ivec2 PHASE_MARKER_PIXEL = ivec2(63, 63);
const ivec4 PHASE_MARKER_RGBA = ivec4(184, 30, 255, 253);

#ifdef DISSOLVE
uniform sampler2D DissolveMaskSampler;
#endif

#ifdef GLINT
uniform sampler2D GlintSampler;
#endif

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
layout(location = 2) in vec4 vertexPerFaceColorBack;
layout(location = 3) in vec4 vertexPerFaceColorFront;
#else
layout(location = 2) in vec4 vertexColor;
#endif

#ifndef EMISSIVE
layout(location = 4) in vec4 lightMapColor;
#endif

#ifndef NO_OVERLAY
layout(location = 5) in vec4 overlayColor;
#endif

layout(location = 6) in vec2 texCoord0;
#ifdef GLINT
layout(location = 7) in vec2 texCoordGlint;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifndef NO_OVERLAY
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    #endif

    #ifndef EMISSIVE
    color *= lightMapColor;
    #endif

    #ifdef GLINT
    vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);
    // Matches BlendFuntion.GLINT
    color.rgb += glintColor.rgb * glintColor.rgb;
    #endif

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
}

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    bool isPhaseLeone = false;
    if (all(equal(textureSize(Sampler0, 0), ivec2(64, 64)))) {
        ivec4 phaseMarker = ivec4(round(texelFetch(Sampler0, PHASE_MARKER_PIXEL, 0) * 255.0));
        isPhaseLeone = all(equal(phaseMarker, PHASE_MARKER_RGBA));
    }

    #ifdef OIT_ADDITIVE
    color.a = min(0.99, color.a);
    #endif

    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    #ifdef PER_FACE_LIGHTING
    vec4 faceVertexColor = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
    #else
    vec4 faceVertexColor = vertexColor;
    #endif

    if (isPhaseLeone) {
        float distancePhase = clamp((sphericalVertexDistance - 5.0) / 2.0, 0.0, 1.0);
        float glow = sin(distancePhase * 3.14159265359);
        float fade = 1.0 - smoothstep(5.0, 7.0, sphericalVertexDistance);
        uint pixelHash = uint(gl_FragCoord.x) * 1664525u + uint(gl_FragCoord.y) * 1013904223u;
        pixelHash ^= pixelHash >> 16u;
        pixelHash *= 2246822519u;
        float threshold = float(pixelHash & 65535u) / 65535.0;
        if (fade <= 0.0 || threshold > fade) discard;
        color.a = 1.0;
        color.rgb = mix(color.rgb, vec3(184.0, 30.0, 255.0) / 255.0, glow * 0.58);
    }

    #ifdef DISSOLVE
    if (faceVertexColor.a < texture(DissolveMaskSampler, texCoord0).a) {
        discard;
    }
    // The dissolve effect entirely replaces translucency
    faceVertexColor.a = 1.0;
    #endif

    color *= faceVertexColor * ColorModulator;

    #ifdef GLINT
    color.a = max(color.a, GlintAlpha);
    #endif

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    fragColor = laser_unmark_ordinary_color(fragColor);
    #endif
}
