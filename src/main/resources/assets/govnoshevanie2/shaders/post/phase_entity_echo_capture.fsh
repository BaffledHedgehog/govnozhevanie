#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:globals.glsl>
#include <govnoshevanie2:phase_history.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D OutlineSampler;
uniform sampler2D HistorySampler;
uniform sampler2D AgeSampler;
uniform sampler2D PreviousLiveSampler;
layout(location = 0) out vec4 fragColor;

uint currentTick() {
    return uint(floor(fract(GameTime) * 24000.0));
}

uint ageTicks(vec4 age) {
    uint captured = uint(round(age.r * 255.0)) | (uint(round(age.g * 255.0)) << 8u);
    uint now = currentTick();
    return now >= captured ? now - captured : now + 24000u - captured;
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 outline = texelFetch(OutlineSampler, pixel, 0);
    vec4 age = texelFetch(AgeSampler, pixel, 0);
    vec4 held = texelFetch(HistorySampler, pixel, 0);
    vec4 previousLive = texelFetch(PreviousLiveSampler, pixel, 0);
    bool echoMask = abs(outline.a - 253.0 / 255.0) < 0.0015;
    bool stillValid = age.a > 0.5 && ageTicks(age) <= 42u;
    vec3 current = texelFetch(SceneSampler, pixel, 0).rgb;

    if (echoMask && !stillValid) {
        fragColor = vec4(current, 1.0);
    } else if (stillValid) {
        fragColor = phase_history_update(held, current, previousLive.rgb,
            previousLive.a > 0.5, pixel, 1.0 / 255.0, 1.0);
    } else {
        fragColor = vec4(0.0);
    }
}
