#version 330
#extension GL_ARB_separate_shader_objects : require
// Native Sodium vertex adapter. Upstream license: assets/sodium/LICENSE.md.

#include <sodium:globals.glsl>
#include <sodium:fog.glsl>
#include <sodium:chunk_vertex.glsl>

layout(location = 0) out vec4 v_Color;
layout(location = 1) out vec2 v_TexCoord;
layout(location = 2) out vec2 v_FragDistance;
layout(location = 3) out float fadeFactor;
layout(location = 4) noperspective out vec2 gv2_ScopePosition;
layout(location = 5) flat out float gv2_ScopeTime;

uniform isamplerBuffer u_SectionTimeInfo;
#ifdef VULKAN
layout(push_constant) uniform PC {
    vec3 u_RegionOffset;
    int u_CurrentTime;
    uint u_RegionID;
};
#else
uniform vec3 u_RegionOffset;
uniform int u_CurrentTime;
uniform uint u_RegionID;
#endif
#ifndef OIT_ALPHA_ONLY
uniform sampler2D u_LightTex;
#endif

void main() {
    _vert_init();
    uvec3 section = uvec3(_draw_id) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
    vec3 position = _vert_position + u_RegionOffset + vec3(section) * 16.0;
    // 0.9.2 applies the camera offset on the CPU. Newer Sodium moved it into this UBO.
    // Its terrain pipelines also stopped defining USE_VERTEX_COMPRESSION.
    #ifndef USE_VERTEX_COMPRESSION
    position -= u_CameraOffset;
    #endif
    v_FragDistance = getFragDistance(position);
    int chunkFade = texelFetch(u_SectionTimeInfo, int(u_RegionID * 256u + _draw_id)).r;
    fadeFactor = chunkFade < 0 ? 1.0 : clamp(float(u_CurrentTime - chunkFade) * u_FadePeriodInv, 0.0, 1.0);
    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0);
    #ifndef OIT_ALPHA_ONLY
    v_Color = _vert_color * texture(u_LightTex, _vert_tex_light_coord);
    #else
    v_Color = _vert_color;
    #endif
    v_TexCoord = _vert_tex_diffuse_coord_bias * u_TexCoordShrink + _vert_tex_diffuse_coord;
    // Reconstruct screen coordinates in units of viewport height, without adding UBOs
    // or push constants to Sodium's native pipeline layout.
    float aspect = abs(u_ProjectionMatrix[1][1] / u_ProjectionMatrix[0][0]);
    gv2_ScopePosition = gl_Position.xy / gl_Position.w * vec2(aspect, 1.0) * 0.5 + 0.5;
    gv2_ScopeTime = float(u_CurrentTime) / 1200000.0;
}
