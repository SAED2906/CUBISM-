#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 0) out vec3 bodyPosition;
layout(location = 1) out vec2 ringPosition;

void main() {
    float inner = TextureMat[0].w;
    float outer = TextureMat[1].w;
    float tilt = TextureMat[2].w;
    ringPosition = Position.xz * mix(inner, outer, Position.y);
    bodyPosition = vec3(ringPosition.x, sin(tilt) * ringPosition.y, cos(tilt) * ringPosition.y);
    vec3 camera = TextureMat[3].xyz;
    vec3 direction = transpose(mat3(TextureMat)) * (bodyPosition - camera);
    float scale = 40.0 / max(length(camera), 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(direction * scale, 1.0);
}
