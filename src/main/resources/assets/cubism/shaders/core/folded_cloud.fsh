#version 150
uniform vec4 CubismParameters;
uniform vec3 CubismSun;
uniform vec4 FogColor;
in vec2 facePosition;
in float distanceToEye;
in vec4 cellColor;
out vec4 fragColor;

void main() {
    if (any(greaterThan(abs(facePosition), vec2(CubismParameters.z))) || distanceToEye >= CubismParameters.w) discard;
    float fade = 1.0 - smoothstep(0.8 * CubismParameters.w, CubismParameters.w, distanceToEye);
    vec3 color = mix(FogColor.rgb, cellColor.rgb * CubismSun, fade);
    fragColor = vec4(color, cellColor.a * fade);
}
