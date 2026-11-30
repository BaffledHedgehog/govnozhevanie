#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D OutlineSampler;
uniform sampler2D DepthSampler;
layout(location = 0) out vec4 fragColor;

const vec3 PHASE_GLOW = vec3(184.0, 30.0, 255.0) / 255.0;

void main() {
    vec4 outline = texelFetch(OutlineSampler, ivec2(gl_FragCoord.xy), 0);
    if (abs(outline.a - 244.0 / 255.0) < 0.0015) {
        float packedDepth = dot(round(outline.rg * 255.0), vec2(256.0, 1.0));
        float depth = exp2(packedDepth * (32.0 / 65535.0) - 32.0);
        float sceneDepth = texelFetch(DepthSampler, ivec2(gl_FragCoord.xy), 0).r;
        float opacity = sceneDepth <= depth * 1.00035 ? outline.b : 0.0;
        fragColor = vec4(vec3(1.0, 142.0 / 255.0, 50.0 / 255.0) * opacity, opacity);
        return;
    }
    vec3 delta = abs(outline.rgb - PHASE_GLOW);
    if (abs(outline.a - 253.0 / 255.0) < 0.0015 ||
        max(max(delta.r, delta.g), delta.b) > 1.5 / 255.0) {
        fragColor = vec4(0.0);
        return;
    }
    fragColor = vec4(PHASE_GLOW * outline.a, outline.a);
}
