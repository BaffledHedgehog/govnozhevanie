#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
uniform sampler2D BloomSampler;
uniform sampler2D OutlineSampler;
#include <minecraft:globals.glsl>
#include <govnoshevanie2:scope_spiral.glsl>
layout(location = 0) out vec4 fragColor;

const vec3 SCOPE_TEAM = vec3(1.0, 85.0 / 255.0, 1.0);
const float SCOPE_ORE_MARKER_ALPHA = 248.0 / 255.0;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 scene = texelFetch(SceneSampler, pixel, 0);
    vec3 bloom = texelFetch(BloomSampler, pixel, 0).rgb;
    ivec2 headerOrigin = textureSize(OutlineSampler, 0) / 2 - ivec2(1);
    vec4 control = texelFetch(OutlineSampler, headerOrigin, 0);
    bool scopeActive = all(lessThan(abs(control.rgb - vec3(17.0, 233.0, 199.0) / 255.0), vec3(1.5 / 255.0))) &&
        abs(control.a - 250.0 / 255.0) < 0.0015;
    vec4 outline = texelFetch(OutlineSampler, pixel, 0);
    if (scopeActive && all(equal(pixel, headerOrigin))) {
        fragColor = control;
        return;
    }
    if (scopeActive && all(equal(pixel, headerOrigin + ivec2(1, 0)))) {
        fragColor = texelFetch(OutlineSampler, headerOrigin + ivec2(1, 0), 0);
        return;
    }
    bool scopeTeam = all(lessThan(abs(outline.rgb - SCOPE_TEAM), vec3(1.5 / 255.0)));
    bool privateOreMarker = scopeTeam && abs(outline.a - SCOPE_ORE_MARKER_ALPHA) < 0.0015;
    bool scopeTarget = scopeTeam && abs(outline.a - 1.0) < 0.0015;
    if (privateOreMarker) {
        float opacity = scope_spiral(gl_FragCoord.xy, ScreenSize, GameTime);
        fragColor = vec4(mix(scene.rgb, vec3(0.88, 0.42, 1.0), opacity), scene.a);
        return;
    }
    if (scopeActive && scopeTarget) {
        float opacity = scope_spiral(gl_FragCoord.xy, ScreenSize, GameTime);
        fragColor = vec4(mix(scene.rgb, vec3(0.88, 0.42, 1.0), opacity), scene.a);
    } else {
        fragColor = vec4(scene.rgb + bloom * 0.85, scene.a);
    }
}
