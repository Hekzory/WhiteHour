#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fullscreen_triangle.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) out vec4 farPoint;
layout(location = 1) out vec4 nearPoint;
layout(location = 2) flat out vec3 lens;

void main() {
    vec2 screen = fullscreen_triangle_position();
    gl_Position = vec4(screen, 0.5, 1.0);

    // Keep homogeneous endpoints. The sampled reversed Z will interpolate them
    // before perspective division, including bobbing and non-default FOV.
    mat4 unproject = inverse(ProjMat);
    // View bobbing includes a translation inside the projection matrix.
    // The perspective centre projects to (0,0,z,0), independently of
    // reversed Z, the depth range and any off-axis projection.
    vec4 center = unproject[2];
    lens = abs(center.w) > 1e-6 ? center.xyz / center.w : vec3(0);
#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    farPoint = unproject * vec4(screen, 0.0, 1.0);
#else
    farPoint = unproject * vec4(screen, -1.0, 1.0);
#endif
    nearPoint = unproject * vec4(screen, 1.0, 1.0);
}
