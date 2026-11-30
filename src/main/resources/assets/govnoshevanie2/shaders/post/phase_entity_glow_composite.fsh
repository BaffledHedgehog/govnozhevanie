#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
uniform sampler2D BloomSampler;
uniform sampler2D OutlineSampler;
uniform sampler2D DepthSampler;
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
    bool castRay = abs(outline.a - 244.0 / 255.0) < 0.0015;
    if (abs(outline.a - 247.0 / 255.0) < 0.0015 || castRay) {
        float packedDepth = dot(round(outline.rg * 255.0), vec2(256.0, 1.0));
        float circleDepth = exp2(packedDepth * (32.0 / 65535.0) - 32.0);
        float sceneDepth = texelFetch(DepthSampler, pixel, 0).r;
        bool visible = sceneDepth <= circleDepth * 1.00035;
        vec3 result = scene.rgb;
        if (visible && castRay) result = 1.0 - (1.0 - scene.rgb) * (1.0 - vec3(1.0, 142.0 / 255.0, 50.0 / 255.0) * outline.b);
        else if (visible) result = mix(scene.rgb, vec3(234.0, 20.0, 35.0) / 255.0, outline.b);
        result += bloom * .85;
        fragColor = vec4(result, scene.a);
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
