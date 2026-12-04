#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 0) out vec2 sunUv;

void main() {
    vec3 direction = transpose(mat3(TextureMat)) * (Position - TextureMat[3].xyz);
    float scale = 40.0 / max(length(TextureMat[3].xyz), 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(direction * scale, 1.0);
    sunUv = UV0;
}
