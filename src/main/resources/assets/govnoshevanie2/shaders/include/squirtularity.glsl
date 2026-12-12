// Same Schwarzschild ray integration and procedural disk as the world projectile.
// Vanilla GUI item shaders have no access to the already rendered GUI background.
#include <minecraft:globals.glsl>
#include <govnoshevanie2:black_hole_disk.glsl>
#define LBC_BH_TRACE_COUNT 1
const uint holeMask = 1u;
vec4 holeObjects[1];
uvec4 holeStyles[1];
const float BH_REACH = 14.0;
#include <govnoshevanie2:black_hole_gravity.glsl>

vec4 squirtularity(vec2 uv) {
    holeObjects[0] = vec4(0.0, 0.0, 0.0, 1.0);
    vec3 normal = normalize(vec3(0.3214, 0.8830, 0.3420));
    uvec3 n = uvec3(round((normal * .5 + .5) * 1023.0));
    holeStyles[0] = uvec4(n.x | (n.y << 10u) | (n.z << 20u) | (1u << 30u), 0u, 0u, 0u);
    vec3 origin = vec3(0.0, 0.0, 18.0);
    vec3 direction = normalize(vec3((uv - .5) * vec2(12.0, -12.0), -18.0));
    float entry = bhEntry(origin, direction);
    if (entry > 1e25) return vec4(0.0);
    vec3 position = origin + direction * entry, velocity = direction, emission = vec3(0.0);
    float transmission = 1.0;
    float pixelAngle = max(length(dFdx(direction)), length(dFdy(direction)));
    bool shadow = false;
    for (int step = 0; step < 192; step++) {
        float dt; bool captured, nearHorizon;
        vec3 acceleration = bhField(position, velocity, dt, captured, nearHorizon);
        if (captured) { shadow = true; break; }
        if (dt > 1e25) break;
        vec3 halfVelocity = velocity + acceleration * (.5 * dt);
        vec3 next = position + halfVelocity * dt;
        float horizon = nearHorizon ? bhHorizonSegment(position, next) : 2.0;
        if (horizon <= 1.0) next = mix(position, next, horizon);
        bhAccretion(0, position, next, normalize(halfVelocity), pixelAngle, emission, transmission);
        if (horizon <= 1.0) { shadow = true; break; }
        if (transmission < .002) break;
        float unusedStep; bool unusedCapture, unusedHorizon;
        vec3 nextAcceleration = bhField(next, halfVelocity, unusedStep, unusedCapture, unusedHorizon);
        velocity = halfVelocity + nextAcceleration * (.5 * dt);
        position = next;
    }
    float peak = max(emission.r, max(emission.g, emission.b));
    float alpha = shadow ? 1.0 : clamp(1.0 - transmission + peak * .1, 0.0, 1.0);
    if (alpha < .001) return vec4(0.0);
    return vec4(emission / (1.0 + peak) / alpha, alpha);
}
