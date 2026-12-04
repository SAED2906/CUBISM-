#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 sunUv;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, sunUv);
    vec3 surface = max(vec3(0.48, 0.17, 0.025), texel.rgb * texel.a);
    fragColor = vec4(mix(surface, vec3(1.0, 0.98, 0.85), ColorModulator.x * 0.86), 1.0);
}
