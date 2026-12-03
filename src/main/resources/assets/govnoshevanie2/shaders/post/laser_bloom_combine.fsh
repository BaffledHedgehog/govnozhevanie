#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SmallBloomSampler;
uniform sampler2D NearBloomSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(SmallBloomSampler, 0));
    vec3 smallBloom = texture(SmallBloomSampler, uv).rgb;
    vec3 nearBloom = texture(NearBloomSampler, uv).rgb;
    fragColor = vec4(smallBloom + nearBloom * 0.8, 1.0);
}
