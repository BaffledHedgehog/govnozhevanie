#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:laser_material.glsl>

layout(std140) uniform BlitConfig {
    vec2 BlurDir;
};
uniform sampler2D DiffuseSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 pixel = BlurDir / vec2(textureSize(DiffuseSampler, 0));
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(DiffuseSampler, 0));
    vec3 sum = vec3(0.0);
    float alpha = 0.0, total = 0.0;
    for (int i = -4; i <= 4; ++i) {
        float weight = exp(-float(i * i) / 8.0);
        vec4 sampleColor = texture(DiffuseSampler, uv + pixel * float(i));
        sum += laser_decode_radiance(sampleColor.rgb) * weight;
        alpha += sampleColor.a * weight;
        total += weight;
    }
    fragColor = vec4(laser_encode_radiance(sum / total), alpha / total);
}
