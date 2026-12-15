#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
#ifdef GLINT_SPECIAL
layout(location = 5) in vec2 UV3;
#endif
layout(location = 6) in vec3 Normal;
uniform sampler2D Sampler0;

#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif
layout(location = 2) out vec4 vertexColor;
#ifndef OIT_ALPHA_ONLY
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec4 overlayColor;
#endif

layout(location = 5) out vec2 texCoord0;
layout(location = 7) out vec2 laserPlaneCoord;
layout(location = 8) flat out ivec3 laserParameters;
layout(location = 9) out vec2 squirtularityCoord;
layout(location = 10) flat out vec3 nexusCameraOrientation;
layout(location = 11) flat out float nexusPortalDistance;
layout(location = 12) out vec2 nexusPortalUv;
layout(location = 14) flat out float nexusCameraRoll;
#ifdef GLINT
layout(location = 6) out vec2 texCoordGlint;
#endif
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    mat3 viewAxes = mat3(ModelViewMat);
    nexusCameraOrientation = vec3(
        -normalize(viewAxes[0]).z,
        -normalize(viewAxes[1]).z,
        -normalize(viewAxes[2]).z
    );
    nexusPortalDistance = length((ModelViewMat * vec4(0.5, 0.5, 0.5, 1.0)).xyz);
    vec2 screenAxis = viewAxes[0].xy;
    if (dot(screenAxis, screenAxis) < 0.00000001) {
        screenAxis = vec2(viewAxes[2].y, -viewAxes[2].x);
    }
    nexusCameraRoll = atan(screenAxis.y, screenAxis.x);
    // FaceBakery stores model positions as block coordinates divided by 16.
    // Using local X/Z also keeps both sides aligned regardless of face UV order.
    nexusPortalUv = clamp(Position.xz, vec2(0.0), vec2(1.0));

    #ifndef OIT_ALPHA_ONLY
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    #endif
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);
    #ifndef OIT_ALPHA_ONLY
    lightMapColor = sample_lightmap(Sampler2, UV2);
    overlayColor = texelFetch(Sampler1, UV1, 0);
    #endif

    texCoord0 = UV0;
    // The miniature hole's padded carrier is twice as wide; widen its ray
    // domain equally so its visible size stays fixed and the disk is not cut.
    squirtularityCoord = fract(UV0 * vec2(textureSize(Sampler0, 0))) * 4.0 - 1.5;
    laserParameters = ivec3(round(Color.rgb * 255.0));
    laserPlaneCoord = vec2(0.0);
    int material = laserParameters.r;
    if ((material >= 248 && material <= 253) || (material >= 160 && material <= 179)) {
        // A quarter-texel inset in our monotone models explicitly identifies
        // each corner, even with native atlas padding and integer edge UVs.
        vec2 corner=step(vec2(.5),fract(UV0*vec2(textureSize(Sampler0,0))));
        laserPlaneCoord=vec2(1.0-corner.y,corner.x*2.0-1.0);
    }
    #ifdef GLINT
    #ifdef GLINT_SPECIAL
    texCoordGlint = (TextureMat * vec4(UV3, 0.0, 1.0)).xy;
    #else
    texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
    #endif
    #endif
}
