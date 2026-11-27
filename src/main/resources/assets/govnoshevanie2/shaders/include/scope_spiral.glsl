float scope_spiral(vec2 pixel, vec2 screenSize, float gameTime) {
    vec2 p = (pixel - screenSize * 0.5) / max(screenSize.y, 1.0);
    float radius = length(p);
    float angle = atan(p.y, p.x);
    float arms = cos(angle * 3.0 + radius * 58.0 - gameTime * 1200.0 * 2.6);
    float line = 1.0 - smoothstep(0.02, 0.12, abs(arms));
    float center = 1.0 - smoothstep(0.0, 0.42, radius);
    return clamp((0.18 + 0.72 * line) * center, 0.18, 0.9);
}
