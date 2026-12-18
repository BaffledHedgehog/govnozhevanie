#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D SkyOpaqueSampler;
layout(location=0) out vec4 fragColor;
void main() {
    vec4 opaque=texelFetch(SkyOpaqueSampler,ivec2(gl_FragCoord.xy),0);
    int red=int(round(opaque.r*255.0));
    bool sky=int(round(opaque.a*255.0))==253 && red>=227 && red<=230
            && all(equal(ivec2(round(opaque.gb*255.0)),ivec2(0)));
    fragColor=sky?vec4(0.0):opaque;
}
