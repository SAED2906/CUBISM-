#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The position is in the cube frame, from the center of the cube. TextureMat is packed by CubeSky as for the air:
// columns 0-2 turn the camera face frame into the cube frame, and column 3 is the camera position in the cube frame.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec3 cubePosition;

void main() {
    vec3 direction = transpose(mat3(TextureMat)) * (Position - TextureMat[3].xyz);
    // A common scale for the whole body preserves perspective and keeps it within the sky projection.
    float scale = 40.0 / max(length(TextureMat[3].xyz), 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(direction * scale, 1.0);
    vertexColor = Color;
    cubePosition = Position;
}
