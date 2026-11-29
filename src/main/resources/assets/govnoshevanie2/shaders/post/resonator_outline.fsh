#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D EdgesSampler;
uniform sampler2D MaskSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 mask = texelFetch(MaskSampler, pixel, 0);
    if (abs(mask.a - 245.0 / 255.0) < 0.0015) {
        float strength = max(max(mask.r, mask.g), mask.b);
        fragColor = vec4(vec3(1.0), strength * 0.72);
    } else {
        fragColor = texelFetch(EdgesSampler, pixel, 0);
    }
}
