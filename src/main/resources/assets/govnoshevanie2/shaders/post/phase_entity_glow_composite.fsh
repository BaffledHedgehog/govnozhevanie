#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
uniform sampler2D BloomSampler;
uniform sampler2D EchoSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 scene = texelFetch(SceneSampler, pixel, 0);
    vec3 bloom = texelFetch(BloomSampler, pixel, 0).rgb;
    vec4 echo = texelFetch(EchoSampler, pixel, 0);
    vec3 ghost = mix(echo.rgb, echo.rgb * vec3(0.76, 0.58, 0.96), 0.28);
    vec3 color = mix(scene.rgb, ghost, step(0.49, echo.a) * 0.84);
    fragColor = vec4(color + bloom * 0.85, scene.a);
}
