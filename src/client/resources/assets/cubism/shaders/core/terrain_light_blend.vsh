#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

uniform sampler2D Sampler2;
uniform sampler2D LightPositiveX;
uniform sampler2D LightNegativeX;
uniform sampler2D LightPositiveZ;
uniform sampler2D LightNegativeZ;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 ChunkOffset;
uniform int FogShape;
uniform vec3 FaceSectionOrigin;
uniform float BlendWidth;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    vec3 position = Position + ChunkOffset;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);
    vertexDistance = fog_distance(position, FogShape);

    // The face occupies the wedge y >= max(abs(x), abs(z)). A shared edge gets equal light from both sides.
    vec3 local = position + FaceSectionOrigin;
    vec4 distanceToSeams = local.y - vec4(local.x, -local.x, local.z, -local.z);
    vec4 weights = 0.5 * (1.0 - clamp(distanceToSeams / BlendWidth, 0.0, 1.0));
    float total = dot(weights, vec4(1.0));
    vec4 light = minecraft_sample_lightmap(Sampler2, UV2);
    if (total > 0.0) {
        vec4 neighbors = weights.x * minecraft_sample_lightmap(LightPositiveX, UV2)
            + weights.y * minecraft_sample_lightmap(LightNegativeX, UV2)
            + weights.z * minecraft_sample_lightmap(LightPositiveZ, UV2)
            + weights.w * minecraft_sample_lightmap(LightNegativeZ, UV2);
        light = mix(light, neighbors / total, min(total, 1.0));
    }
    vertexColor = Color * light;
    texCoord0 = UV0;
}
