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
    for (int y = 0; y < 8; ++y) {
        if (y >= sourceCount.y) break;
        for (int x = 0; x < 8; ++x) {
            if (x >= sourceCount.x) break;
            ivec2 p = min(sourceBegin + ivec2(x, y), sceneSize - ivec2(1));
            // 26.3 uses reversed depth: clear depth 0 is sky, never an opaque laser surface.
            if (texelFetch(DepthSampler, p, 0).r <= 0.0) continue;
            vec4 pixel = texelFetch(SceneSampler, p, 0);
            int marker = int(round(pixel.a * 255.0));
            if (marker == RED_LASER_SCENE_TAG) {
                // Use brightness rather than saturation: the white laser core must
                // still contribute the exchanger's red glow.
                float strength = max(max(pixel.r, pixel.g), pixel.b);
                selected = max(selected, vec3(1.0, 35.0 / 255.0, 30.0 / 255.0) * strength);
            } else if (marker == CYAN_LASER_SCENE_TAG) {
                // Likewise, retain cyan bloom from the pale core.
                float strength = max(max(pixel.r, pixel.g), pixel.b);
                selected = max(selected, vec3(15.0 / 255.0, 225.0 / 255.0, 1.0) * strength);
            } else if (marker == YELLOW_LASER_SCENE_TAG) {
                float strength = max(max(pixel.r, pixel.g), pixel.b);
                selected = max(selected, vec3(1.0, 235.0 / 255.0, 36.0 / 255.0) * strength);
            } else if (marker >= ABSORPTION_LASER_SCENE_TAG && marker <= ABSORPTION_LASER_LAST_TAG) {
                float stage = float(marker - ABSORPTION_LASER_SCENE_TAG) / 19.0;
                vec3 hue = mix(vec3(27.0, 62.0, 104.0), vec3(255.0, 138.0, 32.0), stage);
                hue /= max(max(hue.r, hue.g), hue.b);
                float strength = max(max(pixel.r, pixel.g), pixel.b);
                selected = max(selected, hue * strength);
            }
        }
    }
    fragColor = vec4(selected, max(max(selected.r, selected.g), selected.b));
}
