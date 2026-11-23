#ifndef GOVNOSHEVANIE2_PHASE_HISTORY_GLSL
#define GOVNOSHEVANIE2_PHASE_HISTORY_GLSL

uint phase_history_hash(uvec2 pixel) {
    uint frame = uint(floor(fract(GameTime) * 24000.0 * 8192.0));
    uint hash = pixel.x * 1664525u + pixel.y * 1013904223u + frame * 2246822519u;
    hash ^= hash >> 16u;
    hash *= 2246822519u;
    hash ^= hash >> 13u;
    return hash;
}

uint phase_clock_stamp() {
    return uint(floor(fract(GameTime) * 6144000.0));
}

float phase_age_seconds(vec4 age) {
    if (age.a < 0.5) return 0.0;
    uint captured = uint(round(age.r * 255.0)) | (uint(round(age.g * 255.0)) << 8u) |
        (uint(round(age.b * 255.0)) << 16u);
    uint now = phase_clock_stamp();
    uint elapsed = now >= captured ? now - captured : now + 6144000u - captured;
    return float(elapsed) / 5120.0;
}

float phase_screen_opacity(vec4 age) {
    return 1.0 - smoothstep(0.35, 4.0, phase_age_seconds(age));
}

vec4 phase_history_update(vec4 held, vec3 current, ivec2 pixel, float epsilon, float updateChance) {
    if (held.a < 0.25) return vec4(current, 1.0);
    // Once a pixel washes off the pre-teleport snapshot, it follows the live scene forever.
    if (held.a < 0.75) return vec4(current, 0.5);

    // Keep the ORIGINAL snapshot until an actual live color change wins the random roll.
    vec3 difference = abs(current - held.rgb);
    float amount = max(max(difference.r, difference.g), difference.b);
    if (amount > epsilon &&
        float(phase_history_hash(uvec2(pixel)) & 65535u) / 65535.0 < updateChance) {
        return vec4(current, 0.5);
    }
    return vec4(held.rgb, 1.0);
}

#endif
