#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:laser_material.glsl>

uniform sampler2D DiffuseSampler;
layout(std140) uniform BlitConfig {
    vec2 BlurDir;
};
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 size = vec2(textureSize(DiffuseSampler, 0));
    vec2 uv = gl_FragCoord.xy / size;
    vec2 pixel = BlurDir / size;
    vec3 sum = vec3(0.0);
    float total = 0.0;
    // Dense unit-spaced taps form one continuous Gaussian halo. Wide sparse
    // offsets create visible satellite copies of a thin ray instead of blur.
    for (int i = -15; i <= 15; ++i) {
        float weight = exp(-float(i*i) / 50.0);
        vec4 sampleColor = texture(DiffuseSampler, uv + pixel * float(i));
        sum += laser_decode_radiance(sampleColor.rgb) * sampleColor.a * weight;
        total += weight;
    }
    fragColor = vec4(laser_encode_radiance(sum / total), 1.0);
}
