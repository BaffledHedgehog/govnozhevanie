#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
#include <govnoshevanie2:phase_history.glsl>

uniform sampler2D HistorySampler;
uniform sampler2D AgeSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(0);
    vec4 age = texelFetch(AgeSampler, pixel, 0);
    vec4 history = texelFetch(HistorySampler, pixel, 0);
    if (history.a < 0.49 || age.a > 0.5) {
        fragColor = age;
        return;
    }
    // 24-bit sub-tick clock wraps once per in-game day (20 minutes).
    uint stamp = phase_clock_stamp();
    fragColor = vec4(float(stamp & 255u), float((stamp >> 8u) & 255u),
        float((stamp >> 16u) & 255u), 255.0) / 255.0;
}
