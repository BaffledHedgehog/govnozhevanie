#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = texelFetch(SceneSampler, ivec2(gl_FragCoord.xy), 0);
}
