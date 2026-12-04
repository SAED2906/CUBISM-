#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 uv;
layout(location = 1) in vec4 vertexColor;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 block = texture(Sampler0, fract(uv));
    if (block.a < 0.5) {
        discard;
    }
    fragColor = block * vertexColor;
}
