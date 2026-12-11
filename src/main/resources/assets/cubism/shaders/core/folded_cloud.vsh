#version 150
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 CubismParameters;
in vec3 Position;
in vec4 Color;
out vec2 facePosition;
out float distanceToEye;
out vec4 cellColor;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    facePosition = Position.xz + CubismParameters.xy;
    distanceToEye = length(view.xyz);
    cellColor = Color;
}
