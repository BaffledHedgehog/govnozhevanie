#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:laser_material.glsl>

uniform sampler2D SmallBloomSampler;
uniform sampler2D NearBloomSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(SmallBloomSampler, 0));
    vec3 smallBloom = laser_decode_radiance(texture(SmallBloomSampler, uv).rgb);
    vec3 nearBloom = laser_decode_radiance(texture(NearBloomSampler, uv).rgb);
    vec3 radiance = smallBloom + nearBloom * 4.0;
    float energy = max(max(radiance.r,radiance.g),radiance.b);
    // The target is RGBA8. Store hue and exposure separately so strong yellow
    // or red bloom cannot clip its channels independently and turn white.
    vec3 hue = radiance / max(energy,0.00001);
    fragColor = vec4(hue,1.0-exp(-energy*2.0));
}
