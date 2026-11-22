#ifndef GOVNOSHEVANIE2_PHASE_HISTORY_GLSL
#define GOVNOSHEVANIE2_PHASE_HISTORY_GLSL

uint phase_history_hash(uvec2 pixel) {
    uint frame = uint(floor(GameTime * 24000.0 * 8192.0));
    uint hash = pixel.x * 1664525u + pixel.y * 1013904223u + frame * 2246822519u;
    hash ^= hash >> 16u;
    hash *= 2246822519u;
    hash ^= hash >> 13u;
    return hash;
}

vec4 phase_history_update(vec4 held, vec3 current, vec3 previousLive, bool previousValid,
                          ivec2 pixel, float epsilon, float updateChance) {
    if (held.a < 0.49) return vec4(current, 1.0);

    vec3 difference = abs(current - previousLive);
    float amount = max(max(difference.r, difference.g), difference.b);
    if (held.a > 0.99) {
        if (previousValid && amount > 0.34) return vec4(held.rgb, 0.875);
        if (previousValid && amount > epsilon &&
            float(phase_history_hash(uvec2(pixel)) & 65535u) / 65535.0 < updateChance) {
            return vec4(current, 1.0);
        }
        return held;
    }

    if (held.a > 0.85) return vec4(held.rgb, 0.75);
    if (held.a > 0.70) return vec4(held.rgb, 0.625);
    if (held.a > 0.56) return vec4(held.rgb, 0.5);

    if (previousValid && amount > epsilon &&
        float(phase_history_hash(uvec2(pixel)) & 65535u) / 65535.0 < updateChance) {
        return vec4(current, 0.5);
    }
    return vec4(held.rgb, 0.5);
}

#endif
