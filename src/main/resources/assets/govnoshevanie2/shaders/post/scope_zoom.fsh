#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 size = vec2(textureSize(InSampler, 0));
    vec4 control = texelFetch(InSampler, ivec2(0, 0), 0);
    vec4 fovPayload = texelFetch(InSampler, ivec2(1, 0), 0);
    bool scopeActive = all(lessThan(abs(control.rgb - vec3(17.0, 233.0, 199.0) / 255.0), vec3(1.5 / 255.0))) &&
        abs(control.a - 250.0 / 255.0) < 0.0015;
    bool payloadValid = abs(fovPayload.b - 51.0 / 255.0) < 0.0015 &&
        abs(fovPayload.a - 249.0 / 255.0) < 0.0015;
    if (!scopeActive || !payloadValid) {
        fragColor = texture(InSampler, gl_FragCoord.xy / size);
        return;
    }
    uint highByte = uint(round(fovPayload.r * 255.0));
    uint lowByte = uint(round(fovPayload.g * 255.0));
    float verticalFov = float((highByte << 8u) | lowByte) / 65535.0 * 3.14159265359;
    float oldTangent = tan(verticalFov * 0.5);
    float crop = oldTangent > 0.0
        ? clamp(tan(verticalFov * 0.4) / oldTangent, 0.01, 1.0)
        : 1.0;
    vec2 uv = (gl_FragCoord.xy / size - 0.5) * crop + 0.5;
    fragColor = texture(InSampler, uv);
}
