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
    vec4 previous = texelFetch(HistorySampler, pixel, 0);
    vec4 age = texelFetch(AgeSampler, ivec2(0), 0);

    // Randomness belongs to history updates. Unchanged held pixels stay fixed.
    vec3 color = previous.a > 0.75 ? mix(current.rgb, previous.rgb, phase_screen_opacity(age)) : current.rgb;
    fragColor = vec4(color, current.a);
}
