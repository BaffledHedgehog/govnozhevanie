#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
uniform sampler2D HistorySampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 current = texelFetch(InSampler, pixel, 0);
    vec4 previous = texelFetch(HistorySampler, pixel, 0);

    // Randomness belongs to history updates. Unchanged held pixels stay fixed.
    vec3 color = previous.a >= 0.49 ? previous.rgb : current.rgb;
    fragColor = vec4(color, current.a);
}
