#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 current = texelFetch(InSampler, ivec2(gl_FragCoord.xy), 0);
    fragColor = vec4(current.rgb, 1.0);
}
