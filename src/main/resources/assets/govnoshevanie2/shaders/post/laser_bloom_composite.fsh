#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:laser_material.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D BloomSampler;
layout(location = 0) out vec4 fragColor;

bool linkBackground(ivec2 pixel, float beamDepth, out vec3 color) {
    vec4 sampleColor = texelFetch(SceneSampler, pixel, 0);
    bool marker = int(round(sampleColor.a * 255.0)) == LASER_SCENE_ALPHA_TAG
        && laser_scene_valid_id(laser_scene_id(sampleColor.rgb));
    color = sampleColor.rgb;
    return !marker && texelFetch(DepthSampler, pixel, 0).r <= beamDepth + 0.000001;
}

vec3 linkUnderlay(ivec2 pixel, float beamDepth) {
    ivec2 size = textureSize(SceneSampler, 0);
    ivec2 directions[4] = ivec2[4](ivec2(1,0), ivec2(0,1), ivec2(1,1), ivec2(1,-1));
    vec3 fallback = vec3(0.0); float fallbackCount = 0.0;
    for (int radius = 1; radius <= 8; ++radius) {
        vec3 sum = vec3(0.0); float count = 0.0;
        for (int i = 0; i < 4; ++i) {
            vec3 a, b;
            bool validA = linkBackground(clamp(pixel + directions[i] * radius, ivec2(0), size - 1), beamDepth, a);
            bool validB = linkBackground(clamp(pixel - directions[i] * radius, ivec2(0), size - 1), beamDepth, b);
            if (validA && validB) { sum += a + b; count += 2.0; }
            if (validA) { fallback += a; fallbackCount += 1.0; }
            if (validB) { fallback += b; fallbackCount += 1.0; }
        }
        if (count > 0.0) return sum / count;
    }
    return fallbackCount > 0.0 ? fallback / fallbackCount : vec3(0.0);
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 scene = texelFetch(SceneSampler, pixel, 0);
    vec4 bloom = texture(BloomSampler, gl_FragCoord.xy / vec2(textureSize(SceneSampler, 0)));
    int id = laser_scene_id(scene.rgb);
    float strength = laser_scene_rgb(scene.rgb).r;
    bool taggedSurface = texelFetch(DepthSampler, pixel, 0).r > 0.0
        && int(round(scene.a * 255.0)) == LASER_SCENE_ALPHA_TAG
        && laser_scene_valid_id(id) && strength > 0.0;
    if (taggedSurface) {
        if (id == LASER_STAR_ID) scene.rgb = vec3(1.0, 35.0 / 255.0, 30.0 / 255.0) * strength;
        else if (id == LASER_RED_ID || id == LASER_YELLOW_ID) {
            // Strength is the physical core's pixel coverage, not the hue of
            // an opaque ribbon. A subpixel sample must fade into its underlay;
            // forcing red/yellow to full brightness made distant diagonals
            // shimmer and appear wider than their actual energy profile.
            scene.rgb = strength >= 1.0 ? vec3(1.0)
                : mix(linkUnderlay(pixel, texelFetch(DepthSampler, pixel, 0).r), vec3(1.0), strength);
        }
        else if (id == LASER_CYAN_ID)
            scene.rgb = mix(vec3(15.0 / 255.0, 225.0 / 255.0, 1.0), vec3(1.0), strength);
        else if (id == LASER_LINKED_BARREL_ID)
            scene.rgb = mix(vec3(38.0 / 255.0, 1.0, 72.0 / 255.0), vec3(1.0), strength);
        else if (id == LASER_DIMENSIONAL_SENSOR_ID) scene.rgb = vec3(0.0);
        else if (id == LASER_PHANTOM_MINER_ID) {
            // The marker replaced this pixel's original scene color. Rebuild a
            // local underlay from adjacent non-marker samples before adding the
            // faint purple core, so it remains translucent on light surfaces.
            ivec2 size = textureSize(SceneSampler, 0);
            ivec2 directions[8] = ivec2[8](ivec2(-1, 0), ivec2(1, 0), ivec2(0, -1), ivec2(0, 1),
                ivec2(-1, -1), ivec2(-1, 1), ivec2(1, -1), ivec2(1, 1));
            int radii[6] = int[6](1, 2, 4, 8, 16, 32);
            vec3 underlay = vec3(0.0);
            float samples = 0.0;
            float beamDepth = texelFetch(DepthSampler, pixel, 0).r;
            for (int ring = 0; ring < 6 && samples == 0.0; ++ring) {
                for (int i = 0; i < 8; ++i) {
                    ivec2 neighbor = clamp(pixel + directions[i] * radii[ring], ivec2(0), size - ivec2(1));
                    vec4 neighborScene = texelFetch(SceneSampler, neighbor, 0);
                    int neighborId = laser_scene_id(neighborScene.rgb);
                    bool neighborMarker = int(round(neighborScene.a * 255.0)) == LASER_SCENE_ALPHA_TAG
                        && laser_scene_valid_id(neighborId);
                    float neighborDepth = texelFetch(DepthSampler, neighbor, 0).r;
                    // Reversed depth: a larger value is in front of this beam.
                    if (neighborMarker || neighborDepth > beamDepth + 0.000001) continue;
                    underlay += neighborScene.rgb;
                    samples += 1.0;
                }
            }
            if (samples > 0.0) underlay /= samples;
            scene.rgb = mix(underlay, vec3(152.0 / 255.0, 72.0 / 255.0, 1.0), strength);
        }
        else if (id >= LASER_ABSORPTION_FIRST_ID && id <= LASER_ABSORPTION_LAST_ID) {
            float stage = float(id - LASER_ABSORPTION_FIRST_ID) / 19.0;
            vec3 hue = mix(vec3(27.0, 62.0, 104.0), vec3(255.0, 138.0, 32.0), stage);
            hue /= max(max(hue.r, hue.g), hue.b);
            scene.rgb = mix(hue, vec3(1.0), strength);
        }
        else if (id == LASER_WEAK_POINT_ID) scene.rgb = vec3(.08, .85, 1.0) * strength;
        else scene.rgb = vec3(strength);
    }
    float alpha = taggedSurface ? 1.0 : scene.a;
    vec3 glow = bloom.rgb * bloom.a;
    // Screen blend adds colored light without washing the beam or its hue to white.
    vec3 composed = 1.0 - (1.0 - scene.rgb) * (1.0 - glow);
    // This private material absorbs at its center while its halo remains white.
    // It must not whiten its own black core through the final screen blend.
    if (taggedSurface && id == LASER_DIMENSIONAL_SENSOR_ID) composed *= 1.0 - strength;
    fragColor = vec4(composed, alpha);
}
