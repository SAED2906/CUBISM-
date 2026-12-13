#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec3 bodyPosition;
layout(location = 1) in vec2 ringPosition;
layout(location = 0) out vec4 fragColor;

layout(std140) uniform RingStyle {
    vec4 RingInnerColor;
    vec4 RingOuterColor;
    vec4 RingAppearance;
};

// Smooth radial gaps with antialiasing when the rings become narrow on screen.
float gap(float radius, float center, float width, float pixel) {
    return smoothstep(width, width + pixel, abs(radius - center));
}

void main() {
    float radius = length(ringPosition);
    float radial = (radius - TextureMat[0].w) / (TextureMat[1].w - TextureMat[0].w);
    float pixel = clamp(fwidth(radial), 0.002, 0.20);

    // Draw the portion beyond the closest point of the viewing ray before the planet.
    // Draw the near portion after it. The sky pass has no depth buffer.
    bool foreground = dot(bodyPosition, TextureMat[3].xyz - bodyPosition) > 0.0;
    if (foreground != (ColorModulator.a > 0.0)) {
        discard;
    }

    float edge = smoothstep(0.0, 0.045 + pixel, radial) * (1.0 - smoothstep(0.91, 1.0, radial));
    float divisions = gap(radial, 0.32, 0.018, pixel) * gap(radial, 0.69, 0.035, pixel);
    float broad = 0.5 + 0.5 * cos(37.0 * radial + 0.6 * sin(85.0 * radial));
    float fine = 0.5 + 0.5 * cos(230.0 * radial) * (1.0 - smoothstep(0.003, 0.018, pixel));
    float opacity = RingAppearance.x * edge * mix(divisions, 1.0, RingAppearance.y) * (0.27 + 0.32 * broad + 0.17 * fine);

    // Dim the bands where the central body blocks the direct light.
    float towardSun = dot(bodyPosition, ModelOffset);
    float shadowRadius = TextureMat[3].w;
    float light = towardSun >= 0.0 ? 1.0 : mix(0.28, 1.0,
        smoothstep(0.90, 1.07, length(bodyPosition - towardSun * ModelOffset) / shadowRadius));
    vec3 middle = ColorModulator.rgb;
    vec3 innerColor = mix(middle, RingInnerColor.rgb, RingInnerColor.a);
    vec3 outerColor = mix(middle, RingOuterColor.rgb, RingOuterColor.a);
    vec3 palette = mix(mix(innerColor, middle, min(1.0, radial * 2.0)), outerColor, max(0.0, radial * 2.0 - 1.0));
    vec3 color = mix(palette * vec3(0.61, 0.49, 0.39), palette, 0.45 + 0.55 * broad);
    fragColor = vec4(color * light * opacity, opacity);
}
