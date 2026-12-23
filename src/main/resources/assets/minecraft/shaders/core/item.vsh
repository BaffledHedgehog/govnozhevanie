#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <govnoshevanie2:nexus_portal_cache.glsl>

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
layout(location = 10) out vec3 nexusViewPosition;
layout(location = 12) out vec2 nexusPortalUv;
layout(location = 13) flat out float nexusFocalScale;
layout(location = 14) flat out vec2 nexusCacheOrigin;
layout(location = 15) flat out int nexusPortalMaterial;
#ifdef GLINT
layout(location = 6) out vec2 texCoordGlint;
#endif
void main() {
    vec4 viewPosition = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPosition;
    nexusViewPosition = viewPosition.xyz;
    // ProjMat's vertical focal coefficient changes with vanilla and mod zoom.
    // Normalize to the usual 70 degree view so the portal uses that zoom too.
    nexusFocalScale = max(ProjMat[1][1], 0.0001) / 1.428148;
    // Batched item vertices already carry pose transforms: Position.xz is not
    // the model's unit square and collapses a portal axis at oblique views.
    // The carrier's quarter-texel inset identifies its four corners in the atlas.
    nexusPortalUv = step(vec2(0.5), fract(UV0 * vec2(textureSize(Sampler0, 0))));
    nexusPortalMaterial = 0;
    nexusCacheOrigin = vec2(0.0);
    // Two independent markers: legal display brightness 14/15 and the sprite's
    // constant alpha. RGB remains exactly vanilla magma in every animation frame.
    ivec2 meteorPixel=clamp(ivec2(floor(UV0*vec2(textureSize(Sampler0,0)))),ivec2(0),textureSize(Sampler0,0)-ivec2(1));
    if (all(equal(UV2,ivec2(224,240))) && int(round(texelFetch(Sampler0,meteorPixel,0).a*255.0))==252) {
        nexusPortalMaterial=2;
        // Actual world perspective, including third-person parallax. Relax only
        // the far depth plane for the marked meteor, preserving terrain occlusion.
        if (gl_Position.w>0.0) {
            // RenderPearl uses reversed depth: the far plane is zero, not one.
            #ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
            gl_Position.z=max(gl_Position.z,gl_Position.w*0.0000001);
            #else
            gl_Position.z=max(gl_Position.z,gl_Position.w*(-0.9999998));
            #endif
        }
    }
    ivec3 materialColor = ivec3(round(Color.rgb * 255.0));
    if (all(equal(materialColor, ivec3(31,149,211))) || (materialColor.r >= 32 && materialColor.r <= 63)) {
        ivec2 pixel = ivec2(floor(UV0 * vec2(textureSize(Sampler0, 0))));
        if (all(equal(ivec4(round(texelFetch(Sampler0,pixel,0)*255.0)),ivec4(41,197,83,239)))) {
            nexusPortalMaterial = 1;
            nexusCacheOrigin = vec2(pixel) - nexusPortalUv * float(NEXUS_CACHE_TILE*NEXUS_CACHE_GRID-1);
        }
    }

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
