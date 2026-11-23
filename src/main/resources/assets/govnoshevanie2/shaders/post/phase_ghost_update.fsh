#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
#include <govnoshevanie2:phase_history.glsl>

uniform sampler2D InSampler;
uniform sampler2D HistorySampler;
uniform sampler2D AgeSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 current = texelFetch(InSampler, pixel, 0);
    vec4 held = texelFetch(HistorySampler, pixel, 0);

    vec4 age = texelFetch(AgeSampler, ivec2(0), 0);
    float chance = phase_age_seconds(age) >= 0.35 ? 0.01 : 0.0;
    fragColor = phase_history_update(held, current.rgb, pixel, 1.0 / 255.0, chance);
}
