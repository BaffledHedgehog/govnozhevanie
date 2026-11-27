#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:globals.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 texCoord0;
layout(location = 2) out float phaseDistance;

void main() {
    bool scopeController = all(equal(ivec3(round(Color.rgb * 255.0)), ivec3(17, 233, 199)));
    if (scopeController) {
        int vertex = gl_VertexIndex & 3;
        vec2 corner = vec2(float(((vertex + 1) >> 1) & 1), float((vertex >> 1) & 1));
        gl_Position = vec4(corner * (4.0 / ScreenSize) - 2.0 / ScreenSize, 0.0, 1.0);
        vertexColor = Color;
        texCoord0 = UV0;
        // The projection scale carries the local client's actual vertical FoV.
        phaseDistance = ProjMat[1][1];
        return;
    }
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;
    texCoord0 = UV0;
    phaseDistance = length(Position);
}
