#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D OutlineSampler;
layout(location=0) out vec4 fragColor;
void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    if (pixel.y >= 2) {
        int opposite = textureSize(OutlineSampler, 0).y - 1 - pixel.y;
        ivec3 lower = ivec3(round(texelFetch(OutlineSampler, ivec2(56, pixel.y), 0).rgb * 255.0));
        ivec3 upper = ivec3(round(texelFetch(OutlineSampler, ivec2(56, opposite), 0).rgb * 255.0));
        if (any(notEqual(lower, ivec3(66,72,101))) && all(equal(upper, ivec3(66,72,101))))
            pixel.y = opposite;
    }
    fragColor = texelFetch(OutlineSampler, pixel, 0);
}
