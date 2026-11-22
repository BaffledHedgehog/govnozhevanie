#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>

uniform sampler2D OutlineSampler;
uniform sampler2D AgeSampler;
layout(location = 0) out vec4 fragColor;

uint currentTick() {
    return uint(floor(fract(GameTime) * 24000.0));
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 outline = texelFetch(OutlineSampler, pixel, 0);
    vec4 age = texelFetch(AgeSampler, pixel, 0);
    bool echoMask = abs(outline.a - 253.0 / 255.0) < 0.0015;
    bool stillValid = false;
    if (age.a > 0.5) {
        uint captured = uint(round(age.r * 255.0)) | (uint(round(age.g * 255.0)) << 8u);
        uint now = currentTick();
        uint elapsed = now >= captured ? now - captured : now + 24000u - captured;
        stillValid = elapsed <= 42u;
    }
    if (echoMask && !stillValid) {
        uint tick = currentTick();
        fragColor = vec4(float(tick & 255u) / 255.0, float((tick >> 8u) & 255u) / 255.0, 0.0, 1.0);
    } else if (stillValid) {
        fragColor = age;
    } else {
        fragColor = vec4(0.0);
    }
}
