#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:laser_material.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D BloomSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 scene = texelFetch(SceneSampler, pixel, 0);
    vec3 bloom = texture(BloomSampler, gl_FragCoord.xy / vec2(textureSize(SceneSampler, 0))).rgb;
    int id = laser_scene_id(scene.rgb);
    float strength = laser_scene_rgb(scene.rgb).r;
    bool taggedSurface = texelFetch(DepthSampler, pixel, 0).r > 0.0
        && int(round(scene.a * 255.0)) == LASER_SCENE_ALPHA_TAG
        && laser_scene_valid_id(id) && strength > 0.0;
    if (taggedSurface) {
        if (id == LASER_STAR_ID) scene.rgb = vec3(1.0, 35.0 / 255.0, 30.0 / 255.0) * strength;
        else if (id == LASER_RED_ID)
            scene.rgb = mix(vec3(1.0, 35.0 / 255.0, 30.0 / 255.0), vec3(1.0), strength);
        else if (id == LASER_CYAN_ID)
            scene.rgb = mix(vec3(15.0 / 255.0, 225.0 / 255.0, 1.0), vec3(1.0), strength);
        else if (id == LASER_YELLOW_ID)
            scene.rgb = mix(vec3(1.0, 235.0 / 255.0, 36.0 / 255.0), vec3(1.0), strength);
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
    vec3 glow = clamp(bloom * 2.0, 0.0, 1.0);
    // Screen blend adds colored light without washing the beam or its hue to white.
    fragColor = vec4(1.0 - (1.0 - scene.rgb) * (1.0 - glow), alpha);
}
