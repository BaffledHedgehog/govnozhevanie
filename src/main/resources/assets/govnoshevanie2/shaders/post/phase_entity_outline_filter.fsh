#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;

const vec3 PHASE_BODY = vec3(184.0, 30.0, 255.0) / 255.0;
const vec3 SCOPE_CONTROL = vec3(17.0, 233.0, 199.0) / 255.0;
const vec3 SCOPE_TEAM = vec3(1.0, 85.0 / 255.0, 1.0);
const float SCOPE_ORE_MARKER_ALPHA = 248.0 / 255.0;

void main() {
    vec4 pixel = texelFetch(InSampler, ivec2(gl_FragCoord.xy), 0);
    vec4 control = texelFetch(InSampler, ivec2(0), 0);
    bool scopeActive = all(lessThan(abs(control.rgb - SCOPE_CONTROL), vec3(1.5 / 255.0))) &&
        abs(control.a - 250.0 / 255.0) < 0.0015;
    bool controlPixel = all(lessThan(abs(pixel.rgb - SCOPE_CONTROL), vec3(1.5 / 255.0))) &&
        abs(pixel.a - 250.0 / 255.0) < 0.0015;
    bool privateOreMarker = all(lessThan(abs(pixel.rgb - SCOPE_TEAM), vec3(1.5 / 255.0))) &&
        abs(pixel.a - SCOPE_ORE_MARKER_ALPHA) < 0.0015;
    bool scopeMobOutline = scopeActive &&
        all(lessThan(abs(pixel.rgb - SCOPE_TEAM), vec3(1.5 / 255.0))) &&
        abs(pixel.a - 1.0) < 0.0015;
    if (controlPixel || privateOreMarker || scopeMobOutline) {
        fragColor = vec4(0.0);
        return;
    }
    vec3 bodyDelta = abs(pixel.rgb - PHASE_BODY);
    bool phaseBody = max(max(bodyDelta.r, bodyDelta.g), bodyDelta.b) < 1.5 / 255.0;
    bool phaseEcho = abs(pixel.a - 253.0 / 255.0) < 0.0015;
    fragColor = phaseBody || phaseEcho ? vec4(0.0) : pixel;
}
