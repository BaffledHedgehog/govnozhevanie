#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:globals.glsl>
#include <govnoshevanie2:zone_data.glsl>
#include <govnoshevanie2:black_hole_data.glsl>
uniform sampler2D Sampler0;

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 texCoord0;
layout(location = 2) out float phaseDistance;
layout(location = 3) flat out int holeDataIndex;
layout(location = 4) out float holeDataValue;

void main() {
    holeDataIndex = -1;
    holeDataValue = 0.0;
    int holeSlot = lbc_bh_slot(Color.rgb);
    if (holeSlot >= 0) {
        int tag = lbc_zone_tag(UV0, textureSize(Sampler0, 0));
        vertexColor = Color;
        texCoord0 = UV0;
        phaseDistance = 0.0;
        gl_Position = vec4(4.0, 4.0, 0.0, 1.0);
        if (tag < 57) {
            holeDataIndex = tag;
            int field = tag / 2;
            if (field < 12) holeDataValue = Position[field % 3];
            else if (tag != 56) {
                mat4 invVP = inverse(ProjMat * ModelViewMat);
                int component = field - 12;
                holeDataValue = invVP[component / 4][component % 4];
            }
            int corner = gl_VertexIndex & 3;
            vec2 edge = vec2((corner == 0 || corner == 3) ? 0.0 : 1.0, corner < 2 ? 0.0 : 1.0);
            vec2 pixel = vec2(tag, LBC_BH_FIRST_ROW + holeSlot) + edge;
            gl_Position = vec4(pixel / ScreenSize * 2.0 - 1.0, 0.0, 1.0);
        }
        return;
    }
    bool scopeController = all(equal(ivec3(round(Color.rgb * 255.0)), ivec3(17, 233, 199)));
    if (scopeController) {
        int vertex = gl_VertexIndex & 3;
        vec2 corner = vec2(float(((vertex + 1) >> 1) & 1), float((vertex >> 1) & 1));
        gl_Position = vec4(corner * (4.0 / ScreenSize) - 2.0 / ScreenSize, 0.0, 1.0);
        vertexColor = Color;
        texCoord0 = UV0;
        phaseDistance = 0.0;
        return;
    }
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;
    texCoord0 = UV0;
    phaseDistance = length(Position);
}
