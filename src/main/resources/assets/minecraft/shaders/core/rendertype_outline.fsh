#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;
layout(location = 2) in float phaseDistance;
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
    vec4 textureColor = texture(Sampler0, texCoord0);
    bool scopeController = all(equal(ivec3(round(vertexColor.rgb * 255.0)), SCOPE_CONTROL_RGB));
    if (scopeController) {
        if (int(round(textureColor.a * 255.0)) != 250) discard;
        ivec2 pixel = ivec2(gl_FragCoord.xy);
        ivec2 headerPixel = pixel - scopeHeaderOrigin();
        if (all(equal(headerPixel, ivec2(0, 0)))) {
            fragColor = vec4(vec3(SCOPE_CONTROL_RGB) / 255.0, 250.0 / 255.0);
        } else if (all(equal(headerPixel, ivec2(1, 0)))) {
            float verticalFov = 2.0 * atan(1.0 / max(phaseDistance, 0.000001)) / 3.14159265359;
            uint encodedFov = uint(round(clamp(verticalFov, 0.0, 1.0) * 65535.0));
            fragColor = vec4(float(encodedFov >> 8u) / 255.0,
                             float(encodedFov & 255u) / 255.0,
                             51.0 / 255.0, 249.0 / 255.0);
        } else {
            discard;
        }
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
