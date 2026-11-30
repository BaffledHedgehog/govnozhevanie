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
    ivec4 laserTexel = ivec4(round(color * 255.0));
    bool exchangerLaser = all(equal(laserTexel, ivec4(255, 35, 30, 255)));
    bool minerLaser = all(equal(laserTexel, ivec4(15, 225, 255, 255)));
    bool absorptionLaser = all(equal(laserTexel, ivec4(14, 52, 91, 255)));
    bool castingStar = all(equal(laserTexel, ivec4(254, 35, 30, 255)));
    bool crimsonCircle = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 221.0 / 47.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 7.0 / 47.0) < 0.001;
    vec4 materialColor = vertexColor;
    if (crimsonCircle) materialColor.rgb = vec3(vertexColor.b / (47.0 / 255.0));
    if (absorptionLaser) { color = vec4(vertexColor.rgb, 1.0); materialColor.rgb = vec3(1.0); }
    if (exchangerLaser || minerLaser) materialColor.rgb = vec3(1.0);
    if (castingStar) {
        float pulse = vertexColor.r > 0.001 ? clamp(vertexColor.g / vertexColor.r, 0.0, 1.0) : 0.0;
        if (pulse <= 0.001) discard;
        color.rgb = vec3(1.0, 35.0 / 255.0, 30.0 / 255.0);
        materialColor.rgb = vec3(pulse);
    }
    if (all(equal(ivec4(round(color * 255.0)), ivec4(91, 174, 203, 245)))) discard;
    // Adapted academy warning sphere material: preserve its translucent orange shell.
    // Exact RGBA distinguishes it from ordinary item textures and our other alpha tags.
    if (all(equal(ivec4(round(color * 255.0)), ivec4(255, 142, 50, 249)))) {
        color.a = 0.20;
        materialColor.rgb = vec3(1.0);
    }
    // The material's actual sprite alpha is 20/255. Dither its coverage so cutout item
    // pipelines can show it too; leave unrelated low-alpha textures untouched.
    bool phantomPearl = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 85.0 / 255.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 204.0 / 255.0) < 0.001 &&
        int(round(color.a * 255.0)) == 20;
    if (phantomPearl) {
        uint sampleId = uint(gl_FragCoord.x) * 1664525u + uint(gl_FragCoord.y) * 1013904223u;
        sampleId ^= sampleId >> 16u;
        sampleId *= 2246822519u;
        if (float(sampleId & 65535u) / 65535.0 >= 20.0 / 255.0) discard;
        color.a = 1.0;
        materialColor.rgb = vec3(vertexColor.b);
    }
    bool scopeControlTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 17.0 / 199.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 233.0 / 199.0) < 0.001;
    bool scopeOreTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 1.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 85.0 / 255.0) < 0.001;
    // Outline-only ore volumes share the private control texture. Their outline
    // pass stays visible through terrain; the normal/depth/OIT passes draw nothing.
    if ((scopeControlTint || scopeOreTint) && int(round(color.a * 255.0)) == 250) discard;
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
    #ifndef OIT_ACCUMULATE
    if (crimsonCircle) {
        uint coverageHash = uint(gl_FragCoord.x) * 1664525u + uint(gl_FragCoord.y) * 1013904223u;
        coverageHash ^= coverageHash >> 16u;
        coverageHash *= 2246822519u;
        if (float(coverageHash & 65535u) / 65535.0 >= clamp(color.a, 0.0, 1.0)) discard;
        color.a = 1.0;
    }
    #endif
    fragColor = calculateFinalColor(color);
    // Carry private beam IDs in alpha to the always-run end-of-frame effect.
    // The scene remains fully depth tested; the post pass only blooms visible pixels.
    #ifndef OIT_ACCUMULATE
        if (exchangerLaser || castingStar) fragColor.a = float(RED_LASER_SCENE_TAG) / 255.0;
        else if (minerLaser) fragColor.a = float(CYAN_LASER_SCENE_TAG) / 255.0;
        else if (absorptionLaser) fragColor.a = float(ABSORPTION_LASER_SCENE_TAG) / 255.0;
    #endif
    #endif
}
