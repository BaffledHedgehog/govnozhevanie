#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
#include <govnoshevanie2:phase_history.glsl>

uniform sampler2D InSampler;
uniform sampler2D HistorySampler;
uniform sampler2D PreviousLiveSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 current = texelFetch(InSampler, pixel, 0);
    vec4 held = texelFetch(HistorySampler, pixel, 0);
    vec4 previousLive = texelFetch(PreviousLiveSampler, pixel, 0);

    fragColor = phase_history_update(held, current.rgb, previousLive.rgb,
        previousLive.a > 0.5, pixel, 1.0 / 255.0, 0.22);
}
