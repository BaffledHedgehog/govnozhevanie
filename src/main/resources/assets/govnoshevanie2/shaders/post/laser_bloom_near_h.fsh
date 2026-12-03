#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DiffuseSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 size = vec2(textureSize(DiffuseSampler, 0));
    vec2 uv = gl_FragCoord.xy / size;
    vec2 pixel = vec2(4.0, 0.0) / size;
    vec4 center = texture(DiffuseSampler, uv);
    vec3 sum = center.rgb * center.a * 0.227027;
    vec4 sampleA = texture(DiffuseSampler, uv + pixel * 1.384615);
    vec4 sampleB = texture(DiffuseSampler, uv - pixel * 1.384615);
    sum += sampleA.rgb * sampleA.a * 0.316216;
    sum += sampleB.rgb * sampleB.a * 0.316216;
    sampleA = texture(DiffuseSampler, uv + pixel * 3.230769);
    sampleB = texture(DiffuseSampler, uv - pixel * 3.230769);
    sum += sampleA.rgb * sampleA.a * 0.070270;
    sum += sampleB.rgb * sampleB.a * 0.070270;
    fragColor = vec4(sum, 1.0);
}
