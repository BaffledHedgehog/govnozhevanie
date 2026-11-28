#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D OutlineSampler;
layout(location = 0) out vec4 fragColor;

const vec3 PHASE_GLOW = vec3(184.0, 30.0, 255.0) / 255.0;
const vec3 MINER_LASER_GLOW = vec3(105.0, 218.0, 82.0) / 255.0;

void main() {
    vec4 outline = texelFetch(OutlineSampler, ivec2(gl_FragCoord.xy), 0);
    vec3 delta = abs(outline.rgb - PHASE_GLOW);
    ivec4 marker = ivec4(round(outline * 255.0));
    bool minerLaser = all(equal(marker, ivec4(105, 218, 82, 254)));
    if (abs(outline.a - 253.0 / 255.0) < 0.0015 ||
        (!minerLaser && max(max(delta.r, delta.g), delta.b) > 1.5 / 255.0)) {
        fragColor = vec4(0.0);
        return;
    }
    fragColor = vec4((minerLaser ? MINER_LASER_GLOW : PHASE_GLOW) * outline.a, outline.a);
}
