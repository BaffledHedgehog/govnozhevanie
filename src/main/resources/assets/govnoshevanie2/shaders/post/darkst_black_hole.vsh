#version 330
#extension GL_ARB_separate_shader_objects : require
#define GV2_HOLE_UNIFORMS_DECLARED
uniform sampler2D HoleDataSampler;
#include <govnoshevanie2:black_hole_vertex.glsl>
