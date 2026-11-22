#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;

const vec3 PHASE_BODY = vec3(184.0, 30.0, 255.0) / 255.0;

void main() {
    vec4 pixel = texelFetch(InSampler, ivec2(gl_FragCoord.xy), 0);
    vec3 bodyDelta = abs(pixel.rgb - PHASE_BODY);
    bool phaseBody = max(max(bodyDelta.r, bodyDelta.g), bodyDelta.b) < 1.5 / 255.0;
    bool phaseEcho = abs(pixel.a - 253.0 / 255.0) < 0.0015;
    fragColor = phaseBody || phaseEcho ? vec4(0.0) : pixel;
}
