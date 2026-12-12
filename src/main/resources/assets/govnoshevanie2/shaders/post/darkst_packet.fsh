#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:darkst_packet.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D HoleDataSampler;
layout(location=0) out vec4 fragColor;
void main() {
    ivec2 pixel=ivec2(gl_FragCoord.xy), size=textureSize(SceneSampler,0);
    fragColor=texelFetch(SceneSampler,pixel,0);
    int index=holePacketIndex(pixel,size);
    if(index<0 || int(round(fragColor.a*255.0))!=255) return;
    int source=index/6, row=2+source/57;
    ivec3 header=ivec3(round(texelFetch(HoleDataSampler,ivec2(56,row),0).rgb*255.0));
    if(any(notEqual(header,ivec3(66,72,101)))) return;
    ivec3 bytes=ivec3(round(texelFetch(HoleDataSampler,ivec2(source%57,row),0).rgb*255.0));
    int value=bytes[(index%6)/2];
    int nibble=(index&1)==0 ? value>>4 : value&15;
    fragColor.a=float(nibble+1)/255.0;
}
