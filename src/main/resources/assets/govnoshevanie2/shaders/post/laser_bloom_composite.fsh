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
        scene.rgb = id == LASER_STAR_ID
            ? vec3(1.0, 35.0 / 255.0, 30.0 / 255.0) * strength
            : vec3(strength);
    }
    float alpha = taggedSurface ? 1.0 : scene.a;
    vec3 glow = clamp(bloom * 2.0, 0.0, 1.0);
    // Screen blend adds colored light without washing the beam or its hue to white.
    fragColor = vec4(1.0 - (1.0 - scene.rgb) * (1.0 - glow), alpha);
}
