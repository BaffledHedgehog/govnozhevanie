#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform BlitConfig {
    vec2 BlurDir;
};
uniform sampler2D DiffuseSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 pixel = BlurDir / vec2(textureSize(DiffuseSampler, 0));
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(DiffuseSampler, 0));
    vec4 sum = texture(DiffuseSampler, uv) * 0.227027;
    sum += texture(DiffuseSampler, uv + pixel * 1.384615) * 0.316216;
    sum += texture(DiffuseSampler, uv - pixel * 1.384615) * 0.316216;
    sum += texture(DiffuseSampler, uv + pixel * 3.230769) * 0.070270;
    sum += texture(DiffuseSampler, uv - pixel * 3.230769) * 0.070270;
    fragColor = sum;
}
