#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:darkst_packet.glsl>
uniform sampler2D SceneSampler;
layout(location=0) out vec4 fragColor;
void main() {
    ivec2 pixel=ivec2(gl_FragCoord.xy),size=textureSize(SceneSampler,0);
    fragColor=vec4(0.0);
    if(pixel.y<2 || pixel.y>=18 || size.x<=8) return;
    int index=((pixel.y-2)*57+pixel.x)*6;
    ivec3 bytes=ivec3(0);
    for(int component=0;component<3;component++) {
        bool found=false;
        for(int copy=0;copy<2;copy++) {
            int high=int(round(texelFetch(SceneSampler,holePacketAddress(index+component*2,size,copy),0).a*255.0))-1;
            int low=int(round(texelFetch(SceneSampler,holePacketAddress(index+component*2+1,size,copy),0).a*255.0))-1;
            if(high>=0 && high<16 && low>=0 && low<16) { bytes[component]=(high<<4)|low; found=true; break; }
        }
        if(!found)return;
    }
    fragColor=vec4(vec3(bytes)/255.0,0.0);
}
