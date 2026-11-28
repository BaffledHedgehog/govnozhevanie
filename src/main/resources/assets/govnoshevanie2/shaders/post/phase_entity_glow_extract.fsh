#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D OutlineSampler;
layout(location = 0) out vec4 fragColor;

const vec3 PHASE_GLOW = vec3(184.0, 30.0, 255.0) / 255.0;

void main() {
    vec4 outline = texelFetch(OutlineSampler, ivec2(gl_FragCoord.xy), 0);
    vec3 delta = abs(outline.rgb - PHASE_GLOW);
    if (abs(outline.a - 253.0 / 255.0) < 0.0015 ||
        max(max(delta.r, delta.g), delta.b) > 1.5 / 255.0) {
        fragColor = vec4(0.0);
        return;
    }
    fragColor = vec4(PHASE_GLOW * outline.a, outline.a);
}
