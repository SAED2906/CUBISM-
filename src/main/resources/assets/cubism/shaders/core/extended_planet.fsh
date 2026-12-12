#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

// ColorModulator contains radius, rounding, opacity and an atmosphere flag. ModelOffset points toward the sun.
// TextureMat column 3 is the camera position in the cube frame.
layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec3 cubePosition;

layout(location = 0) out vec4 fragColor;

const int bayer[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy) & ivec2(3);
    if (TextureMat[1].w <= (float(bayer[pixel.x + pixel.y * 4]) + 0.5) / 16.0) {
        discard;
    }
    float polarScale = TextureMat[0].w;
    vec3 samplePoint = vec3(cubePosition.x, cubePosition.y / polarScale, cubePosition.z);
    float inner = ColorModulator.x - ColorModulator.y;
    vec3 radial = samplePoint - clamp(samplePoint, -inner, inner);
    radial.y /= polarScale;
    vec3 normal = dot(radial, radial) > 0.0 ? normalize(radial) : normalize(cubePosition);
    float day = smoothstep(-0.40, 0.25, dot(normal, ModelOffset));
    vec3 night = mix(vec3(0.34), vec3(0.33, 0.38, 0.49), ColorModulator.w);
    fragColor = vec4(vertexColor.rgb * mix(night, vec3(1.0), day), ColorModulator.z);
}
