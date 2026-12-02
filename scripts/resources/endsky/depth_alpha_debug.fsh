#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    float depth = clamp(texelFetch(DepthSampler, pixel, 0).r, 0.0, 1.0);
    float alpha = texelFetch(SceneSampler, pixel, 0).a;
    uint depth16 = uint(round(depth * 65535.0));
    float depthLow = float(depth16 & 255u) / 255.0;
    float depthHigh = float((depth16 >> 8u) & 255u) / 255.0;
    // Screenshot channels: R/G=depth uint16, B=scene alpha, A=opaque.
    fragColor = vec4(depthLow, depthHigh, alpha, 1.0);
}
