#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef GLINT
#include <minecraft:globals.glsl>
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#ifdef GLINT
uniform sampler2D GlintSampler;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif
layout(location = 2) in vec4 vertexColor;
#ifndef OIT_ALPHA_ONLY
layout(location = 3) in vec4 lightMapColor;
layout(location = 4) in vec4 overlayColor;
#endif
layout(location = 5) in vec2 texCoord0;
#ifdef GLINT
layout(location = 6) in vec2 texCoordGlint;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#ifndef OIT_ALPHA_ONLY
vec4 calculateFinalColor(vec4 color) {
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;

    #ifdef GLINT
    vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);// Glint color modulator?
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
#endif

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    vec4 materialColor = vertexColor;
    bool scopeControlTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 17.0 / 199.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 233.0 / 199.0) < 0.001;
    if (scopeControlTint && int(round(color.a * 255.0)) == 250) discard;
    // Private model tint + alpha tag. Do not discard unrelated semi-opaque item pixels.
    bool phaseEchoTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 213.0 / 255.0) < 0.005;
    if (phaseEchoTint && int(round(color.a * 255.0)) == 253) {
        // Green carries the display's fade; red/blue identify this private tint family.
        float opacity = 1.0 - clamp((vertexColor.g / vertexColor.b * 255.0 - 62.0) / 193.0, 0.0, 1.0);
        uint noise = uint(gl_FragCoord.x) * 1664525u + uint(gl_FragCoord.y) * 1013904223u;
        noise ^= noise >> 16u;
        noise *= 2246822519u;
        if (opacity <= 0.0 || float(noise & 65535u) / 65535.0 > opacity) discard;
        color.a = 1.0;
        materialColor.rgb = vertexColor.b * vec3(213.0, 62.0, 255.0) / 255.0;
    }
    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    color *= materialColor * ColorModulator;

    #ifdef GLINT
    color.a = max(color.a, GlintAlpha);
    #endif

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
