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
    int marker = int(round(scene.a * 255.0));
    bool taggedSurface = texelFetch(DepthSampler, pixel, 0).r > 0.0
        && (marker == RED_LASER_SCENE_TAG || marker == CYAN_LASER_SCENE_TAG
            || (marker >= ABSORPTION_LASER_SCENE_TAG && marker <= ABSORPTION_LASER_LAST_TAG)
            || marker == YELLOW_LASER_SCENE_TAG);
    float alpha = taggedSurface ? 1.0 : scene.a;
    vec3 glow = clamp(bloom * 2.0, 0.0, 1.0);
    // Screen blend adds colored light without washing the beam or its hue to white.
    fragColor = vec4(1.0 - (1.0 - scene.rgb) * (1.0 - glow), alpha);
}
