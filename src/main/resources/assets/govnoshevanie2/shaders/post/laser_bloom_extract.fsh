#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:laser_material.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
layout(location = 0) out vec4 fragColor;

const ivec2 BLOOM_SIZE = ivec2(768, 432);

void main() {
    ivec2 sceneSize = textureSize(SceneSampler, 0);
    ivec2 bloomPixel = ivec2(gl_FragCoord.xy);
    ivec2 sourceBegin = bloomPixel * sceneSize / BLOOM_SIZE;
    ivec2 sourceCount = clamp(ivec2(ceil(vec2(sceneSize) / vec2(BLOOM_SIZE))), ivec2(1), ivec2(8));
    vec3 selected = vec3(0.0);
    float nearWeight = 0.0;
    for (int y = 0; y < 8; ++y) {
        if (y >= sourceCount.y) break;
        for (int x = 0; x < 8; ++x) {
            if (x >= sourceCount.x) break;
            ivec2 p = min(sourceBegin + ivec2(x, y), sceneSize - ivec2(1));
            // 26.3 uses reversed depth: clear depth 0 is sky, never an opaque laser surface.
            if (texelFetch(DepthSampler, p, 0).r <= 0.0) continue;
            vec4 pixel = texelFetch(SceneSampler, p, 0);
            if (int(round(pixel.a * 255.0)) != LASER_SCENE_ALPHA_TAG) continue;
            int id = laser_scene_id(pixel.rgb);
            if (!laser_scene_valid_id(id)) continue;
            vec3 material = laser_scene_rgb(pixel.rgb);
            float strength = max(max(material.r, material.g), material.b);
            if (strength <= 0.0) continue;
            bool beam = id == LASER_RED_ID || id == LASER_CYAN_ID || id == LASER_YELLOW_ID
                || id == LASER_LINKED_BARREL_ID || id == LASER_DIMENSIONAL_SENSOR_ID || (id >= LASER_ABSORPTION_FIRST_ID && id <= LASER_ABSORPTION_LAST_ID);
            // Rays retain a broad halo even at distance. Keep the existing
            // broad-glow energy of stars/weak points separate from this boost.
            nearWeight = max(nearWeight, beam ? 1.0 : .2 * smoothstep(0.001, 0.007, texelFetch(DepthSampler, p, 0).r));
            if (id == LASER_RED_ID) {
                // Use brightness rather than saturation: the white laser core must
                // still contribute the exchanger's red glow.
                selected = max(selected, vec3(1.0, 35.0 / 255.0, 30.0 / 255.0) * strength);
            } else if (id == LASER_CYAN_ID) {
                // Likewise, retain cyan bloom from the pale core.
                selected = max(selected, vec3(15.0 / 255.0, 225.0 / 255.0, 1.0) * strength);
            } else if (id == LASER_YELLOW_ID) {
                selected = max(selected, vec3(1.0, 235.0 / 255.0, 36.0 / 255.0) * strength);
            } else if (id == LASER_LINKED_BARREL_ID) {
                selected = max(selected, vec3(38.0 / 255.0, 1.0, 72.0 / 255.0) * strength);
            } else if (id == LASER_DIMENSIONAL_SENSOR_ID) {
                selected = max(selected, vec3(strength));
            } else if (id == LASER_PHANTOM_MINER_ID) {
                selected = max(selected, vec3(152.0 / 255.0, 72.0 / 255.0, 1.0) * strength * 0.04);
            } else if (id == LASER_STAR_ID) {
                selected = max(selected, vec3(1.0, 35.0 / 255.0, 30.0 / 255.0) * strength);
            } else if (id == LASER_RONIN_ID) {
                selected = max(selected, vec3(153.0 / 216.0, 83.0 / 216.0, 1.0) * strength);
            } else if (id == LASER_WEAK_POINT_ID) {
                selected = max(selected, vec3(.08, .85, 1.0) * strength * .18);
            } else if (id == LASER_WEAK_FLASH_ID) {
                selected = max(selected, vec3(strength));
            } else if (id >= LASER_ABSORPTION_FIRST_ID && id <= LASER_ABSORPTION_LAST_ID) {
                float stage = float(id - LASER_ABSORPTION_FIRST_ID) / 19.0;
                vec3 hue = mix(vec3(27.0, 62.0, 104.0), vec3(255.0, 138.0, 32.0), stage);
                hue /= max(max(hue.r, hue.g), hue.b);
                selected = max(selected, hue * strength);
            }
        }
    }
    fragColor = vec4(laser_encode_radiance(selected), nearWeight);
}
