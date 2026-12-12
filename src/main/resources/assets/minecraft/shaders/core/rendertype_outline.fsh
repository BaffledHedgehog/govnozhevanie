#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;
layout(location = 2) in float phaseDistance;
layout(location = 3) flat in int holeDataIndex;
layout(location = 4) in float holeDataValue;
layout(location = 0) out vec4 fragColor;

const ivec2 PHASE_MARKER_PIXEL = ivec2(63, 63);
const ivec4 PHASE_MARKER_RGBA = ivec4(184, 30, 255, 253);
const ivec3 SCOPE_CONTROL_RGB = ivec3(17, 233, 199);
const ivec3 SCOPE_TEAM_RGB = ivec3(255, 85, 255);

ivec2 scopeHeaderOrigin() {
    return ivec2(ScreenSize * 0.5) - ivec2(1);
}

bool inScopeHeader(ivec2 pixel) {
    ivec2 origin = scopeHeaderOrigin();
    return all(greaterThanEqual(pixel, origin)) && all(lessThan(pixel, origin + ivec2(2)));
}

void main() {
    if (holeDataIndex >= 0) {
        if (holeDataIndex == 56) fragColor = vec4(66.0, 72.0, 101.0, 0.0) / 255.0;
        else {
            uint bits = floatBitsToUint(holeDataValue);
            uint shift = (holeDataIndex & 1) == 0 ? 0u : 16u;
            fragColor = vec4(float((bits >> shift) & 255u), float((bits >> (shift + 8u)) & 255u),
                             (holeDataIndex & 1) == 0 ? 201.0 : 202.0, 0.0) / 255.0;
        }
        return;
    }
    if (gl_FragCoord.x < 57.0 && gl_FragCoord.y >= 2.0 && gl_FragCoord.y < 18.0) discard;
    vec4 textureColor = texture(Sampler0, texCoord0);
    vec3 outlineTint = ColorModulator.rgb * vertexColor.rgb;
    bool castRay = all(equal(ivec4(round(textureColor * 255.0)), ivec4(255, 142, 50, 244)));
    bool crimsonCircle = all(equal(ivec3(round(outlineTint * 255.0)), ivec3(218, 9, 46)));
    if (crimsonCircle || castRay) {
        if (textureColor.a <= 0.0) discard;
        // Logarithmic reversed depth retains useful precision at long range;
        // RG stores depth, B stores the original smooth sprite opacity.
        float encoded = floor(clamp((log2(max(gl_FragCoord.z, exp2(-32.0))) + 32.0) / 32.0,
                                    0.0, 1.0) * 65535.0 + 0.5);
        float opacity = textureColor.a;
        if (castRay) {
            ivec3 timer = ivec3(round(outlineTint * 255.0));
            float startTick = float(timer.g * 256 + timer.b);
            float elapsed = mod(GameTime * 24000.0 - startTick + 24000.0, 24000.0);
            opacity = clamp(1.0 - elapsed / 5.0, 0.0, 1.0);
        }
        fragColor = vec4(floor(encoded / 256.0) / 255.0,
                         mod(encoded, 256.0) / 255.0, opacity, (castRay ? 244.0 : 247.0) / 255.0);
        return;
    }
    if (all(equal(ivec4(round(textureColor * 255.0)), ivec4(91, 174, 203, 245)))) {
        fragColor = vec4(vertexColor.rgb, 245.0 / 255.0);
        return;
    }
    bool scopeController = all(equal(ivec3(round(vertexColor.rgb * 255.0)), SCOPE_CONTROL_RGB));
    if (scopeController) {
        if (int(round(textureColor.a * 255.0)) != 250) discard;
        fragColor = vec4(vec3(SCOPE_CONTROL_RGB) / 255.0, 250.0 / 255.0);
        return;
    }
    if (inScopeHeader(ivec2(gl_FragCoord.xy))) discard;
    if (textureColor.a == 0.0) discard;

    if (all(equal(ivec3(round(vertexColor.rgb * 255.0)), SCOPE_TEAM_RGB))) {
        int markerAlpha = int(round(textureColor.a * 255.0));
        fragColor = markerAlpha == 250
            ? vec4(vec3(SCOPE_TEAM_RGB) / 255.0, 248.0 / 255.0)
            : vec4(vec3(SCOPE_TEAM_RGB) / 255.0, 1.0);
        return;
    }

    bool markedSkin = false;
    if (all(equal(textureSize(Sampler0, 0), ivec2(64, 64)))) {
        ivec4 marker = ivec4(round(texelFetch(Sampler0, PHASE_MARKER_PIXEL, 0) * 255.0));
        markedSkin = all(equal(marker, PHASE_MARKER_RGBA));
    }
    int surfaceAlpha = int(round(textureColor.a * 255.0));
    bool markedEcho = surfaceAlpha == 253 &&
        all(equal(ivec3(round(vertexColor.rgb * 255.0)), ivec3(213, 62, 255)));
    if (markedEcho) {
        fragColor = vec4(textureColor.rgb, 253.0 / 255.0);
        return;
    }
    if (markedSkin) {
        float normalizedDistance = clamp((phaseDistance - 5.0) / 2.0, 0.0, 1.0);
        float bloom = sin(normalizedDistance * 3.14159265359);
        float fade = 1.0 - smoothstep(5.0, 7.0, phaseDistance);
        // Bloom uses the whole silhouette: dithering it by body opacity would
        // shift its aggregate intensity peak away from the 6-block midpoint.
        if (fade <= 0.0 || bloom <= 0.0) discard;
        fragColor = vec4(vec3(184.0, 30.0, 255.0) / 255.0, bloom);
        return;
    }

    fragColor = vec4(ColorModulator.rgb * vertexColor.rgb, ColorModulator.a);
}
