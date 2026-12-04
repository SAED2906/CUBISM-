#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

// ColorModulator contains radius, rounding, opacity and an atmosphere flag. ModelOffset points toward the sun.
// TextureMat column 3 is the camera position in the cube frame.
layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec3 cubePosition;

layout(location = 0) out vec4 fragColor;

void main() {
    float inner = ColorModulator.x - ColorModulator.y;
    vec3 radial = cubePosition - clamp(cubePosition, -inner, inner);
    vec3 normal = dot(radial, radial) > 0.0 ? normalize(radial) : normalize(cubePosition);
    float day = smoothstep(-0.40, 0.25, dot(normal, ModelOffset));
    vec3 night = mix(vec3(0.34), vec3(0.33, 0.38, 0.49), ColorModulator.w);
    fragColor = vec4(vertexColor.rgb * mix(night, vec3(1.0), day), ColorModulator.z);
}
