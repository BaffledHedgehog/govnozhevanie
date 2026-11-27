#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D InSampler;
uniform sampler2D ScopeSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 textureSizePx = textureSize(InSampler, 0);
    vec2 size = vec2(textureSizePx);
    ivec2 headerOrigin = textureSizePx / 2 - ivec2(1);
    vec4 control = texelFetch(InSampler, headerOrigin, 0);
    vec4 fovPayload = texelFetch(InSampler, headerOrigin + ivec2(1, 0), 0);
    bool scopeActive = all(lessThan(abs(control.rgb - vec3(17.0, 233.0, 199.0) / 255.0), vec3(1.5 / 255.0)));
    // This post chain is attached only while using the scope. The lens must also
    // be visible before the controller's first outline frame has arrived.
    float crop = 0.5;
    bool payloadValid = scopeActive && abs(fovPayload.b - 51.0 / 255.0) < 0.0015;
    if (payloadValid) {
        uint highByte = uint(round(fovPayload.r * 255.0));
        uint lowByte = uint(round(fovPayload.g * 255.0));
        float verticalFov = float((highByte << 8u) | lowByte) / 65535.0 * 3.14159265359;
        float oldTangent = tan(verticalFov * 0.5);
        if (oldTangent > 0.0) crop = clamp(tan(verticalFov * 0.25) / oldTangent, 0.01, 1.0);
    }
    vec2 uv = (gl_FragCoord.xy / size - 0.5) * crop + 0.5;
    ivec2 worldPixel = ivec2(uv * size);
    if (all(greaterThanEqual(worldPixel, headerOrigin)) &&
        all(lessThan(worldPixel, headerOrigin + ivec2(2)))) {
        uv.x += 3.0 / size.x;
    }

    float lensSize = min(size.x, size.y) * 1.125;
    vec2 lensUv = (gl_FragCoord.xy - (size - lensSize) * 0.5) / lensSize;
    if (any(lessThan(lensUv, vec2(0.0))) || any(greaterThan(lensUv, vec2(1.0)))) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    vec4 scope = texture(ScopeSampler, vec2(lensUv.x, 1.0 - lensUv.y));
    vec4 world = texture(InSampler, uv);
    fragColor = vec4(mix(world.rgb, scope.rgb, scope.a), 1.0);
}
