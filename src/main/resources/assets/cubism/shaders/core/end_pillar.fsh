#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 uv;
layout(location = 1) in vec4 vertexColor;
layout(location = 0) out vec4 fragColor;

const int bayer[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);

void main() {
    vec4 block = texture(Sampler0, fract(uv));
    ivec2 pixel = ivec2(gl_FragCoord.xy) & ivec2(3);
    if (block.a < 0.5 || vertexColor.a <= (float(bayer[pixel.x + pixel.y * 4]) + 0.5) / 16.0) {
        discard;
    }
    fragColor = vec4(block.rgb * vertexColor.rgb, 1.0);
}
