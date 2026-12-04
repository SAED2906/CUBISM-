#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 sunUv;
layout(location = 0) out vec4 fragColor;

void main() {
    // Vanilla puts the solar core in the central eight pixels and uses the rest for the sprite's halo.
    // Stretch the core across the face. The sky pass supplies the halo around the whole cube.
    vec3 core = texture(Sampler0, mix(vec2(0.390625), vec2(0.609375), sunUv)).rgb;
    vec3 surface = mix(vec3(1.0, 0.98, 0.84), core, 0.22);
    vec3 emission = mix(surface, vec3(1.0, 1.0, 0.99), ColorModulator.x);
    float visibility = ColorModulator.y;
    fragColor = vec4(emission * visibility, visibility);
}
