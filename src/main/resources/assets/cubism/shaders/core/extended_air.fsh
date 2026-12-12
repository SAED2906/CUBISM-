#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

// Inputs, packed into the transform uniforms by CubeSky:
//   TextureMat: columns 0-2 turn the camera face frame into the cube frame. Column 3 is the camera position in the
//               cube frame, and in w the local time at the camera.
//   ColorModulator: x the cube radius, y the edge rounding, z how far the camera is into orbit, 0 to 1, w the sky fog distance of the planet.
//   ModelOffset: the solar direction scaled by the brightest stars.
// Sampler0 holds the vanilla colors over one day: row 0 the sky color with the star brightness in alpha, row 1 the
// fog color, row 2 the sunrise and sunset glow with its strength in alpha.
uniform sampler2D Sampler0;

layout(location = 0) in vec3 faceDirection;

layout(location = 0) out vec4 fragColor;

const float DAY = 24000.0;
const float PI = 3.14159265;
// The air ends this high above the surface, at the build limit.


const float DENSITY = 0.15;
// Where the sun stays lower than this at its highest, as a sine, the time follows the height of the sun as if it rose
// this high. Same as CORNER_REACH in CubeTime.java.
const float CORNER_REACH = 0.5;
const vec3 AXIS = vec3(0.57735027);
const int STEPS = 16;
const float MIN_TRANSMITTANCE = 1.0 / 255.0;

vec2 atmosphereInterval(vec3 camera, vec3 direction, float halfExtent) {
    // A box encloses the rounded atmosphere. Slab tests discard rays that never reach it.
    vec3 inverse = mix(vec3(-1.0), vec3(1.0), step(vec3(0.0), direction)) / max(abs(direction), vec3(1.0e-8));
    vec3 a = (-vec3(halfExtent) - camera) * inverse;
    vec3 b = (vec3(halfExtent) - camera) * inverse;
    vec3 entry = min(a, b);
    vec3 exit = max(a, b);
    return vec2(max(0.0, max(entry.x, max(entry.y, entry.z))), min(exit.x, min(exit.y, exit.z)));
}

#ifdef SPACE
// Sample a seeded celestial sphere, independent of the player's position.
float skyHash(vec3 p) {
    vec3 q = fract(p * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yxz + 33.33);
    return fract((q.x + q.y) * q.z);
}

float skyNoise(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec4 a = vec4(skyHash(cell), skyHash(cell + vec3(1,0,0)), skyHash(cell + vec3(0,1,0)), skyHash(cell + vec3(1,1,0)));
    vec4 b = vec4(skyHash(cell + vec3(0,0,1)), skyHash(cell + vec3(1,0,1)), skyHash(cell + vec3(0,1,1)), skyHash(cell + vec3(1,1,1)));
    vec4 corners = mix(a, b, f.z);
    return mix(mix(corners.x, corners.y, f.x), mix(corners.z, corners.w, f.x), f.y);
}

vec3 skyStars(vec3 direction, float seed, float scale, float density) {
    vec3 axis = abs(direction);
    vec2 plane;
    float side;
    if (axis.x >= max(axis.y, axis.z)) {
        plane = direction.yz / axis.x;
        side = direction.x > 0.0 ? 1.0 : 2.0;
    } else if (axis.y >= axis.z) {
        plane = direction.xz / axis.y;
        side = direction.y > 0.0 ? 3.0 : 4.0;
    } else {
        plane = direction.xy / axis.z;
        side = direction.z > 0.0 ? 5.0 : 6.0;
    }
    vec2 grid = (plane * 0.5 + 0.5) * scale;
    vec3 id = vec3(floor(grid), side * 37.0 + seed);
    float presence = skyHash(id);
    float brightness = skyHash(id + 11.0);
    vec2 center = 0.25 + 0.5 * vec2(skyHash(id + 21.0), skyHash(id + 31.0));
    float radius = mix(0.034, 0.148, pow(brightness, 5.0));
    // Differentiate the ray, since projected atlas coordinates jump between faces.
    float pixel = clamp(length(fwidth(direction)) * scale * 0.38, 0.015, 0.22);
    float d = length(fract(grid) - center);
    float point = 1.0 - smoothstep(max(0.0, radius - pixel), radius + pixel, d);
    point *= smoothstep(0.0, max(pixel, 0.016), radius) * step(presence, density);
    float temperature = skyHash(id + 41.0);
    vec3 color = mix(vec3(1.0, 0.75, 0.55), vec3(0.65, 0.79, 1.0), temperature);
    color = mix(vec3(1.0), color, 0.54);
    return color * point * (0.13 + 0.87 * pow(brightness, 4.0));
}

vec3 proceduralNightSky(vec3 direction, float seed) {
    vec3 pole = normalize(vec3(0.40, 0.69, -0.60));
    vec3 galacticCenter = normalize(cross(pole, vec3(0,0,1)));
    vec3 p = direction + vec3(seed * 0.017, seed * 0.031, seed * 0.007);
    float latitude = dot(direction, pole);
    float bulge = pow(max(0.0, dot(direction, galacticCenter)), 6.0);
    float band = exp(-abs(latitude) * (12.0 - 5.0 * bulge));
    float dust = skyNoise(p * 13.0) * 0.65 + skyNoise(p * 36.0) * 0.35;
    float dustLane = exp(-abs(latitude + (dust - 0.5) * 0.21) * 30.0);
    float clouds = band * (0.24 + 0.85 * dust) * (1.0 - dustLane * 0.70);
    vec3 haze = mix(vec3(0.28, 0.39, 0.72), vec3(0.84, 0.61, 0.43), bulge);
    vec3 stars = skyStars(direction, seed, 96.0, 0.085 + band * 0.16);
    stars += 0.30 * skyStars(direction, seed + 53.0, 240.0, 0.075 + band * 0.29);
    return haze * clouds * (0.19 + 0.13 * bulge) + stars;
}
#endif

// The fourth sky parameter carries three transitions and a wave, all keyed to the server deadline.
vec3 expeditionSky(vec3 ray, float seed, float phase) {
    float swell = smoothstep(0.0, 1.0, phase);
    float collapse = smoothstep(1.0, 2.0, phase);
    float wave = clamp(phase - 3.0, 0.0, 1.0);
    vec3 star = normalize(vec3(-0.54, 0.48, -0.69));
    float angle = acos(clamp(dot(ray, star), -1.0, 1.0));
    vec3 tint = mix(vec3(0.08, 0.16, 0.28), vec3(0.26, 0.09, 0.19), fract(seed * 0.131));
    vec3 sky = tint * (0.32 + 0.68 * exp(-abs(ray.y) * 3.0));
    sky += proceduralNightSky(ray, seed) * 0.80;

    if (phase < 3.0) {
        float radius = mix(mix(0.039, 0.205, swell), 0.012, collapse);
        vec3 plasma = mix(vec3(1.0, 0.52, 0.22), vec3(1.0, 0.24, 0.16), swell);
        plasma = mix(plasma, vec3(0.85, 0.92, 1.0), collapse);
        float corona = exp(-max(0.0, angle - radius) / max(0.009, radius * 0.65));
        float arc = exp(-abs(angle / radius - 1.06) * 13.0);
        sky *= 1.0 - 0.78 * collapse;
        if (angle < radius * 1.9) {
            vec3 right = normalize(cross(star, vec3(0.0, 1.0, 0.0)));
            vec3 up = cross(right, star);
            vec2 surface = vec2(dot(ray, right), dot(ray, up)) / radius;
            float flicker = skyNoise(vec3(surface * 7.0, seed * 0.019 + phase * 1.7));
            float granules = skyNoise(vec3(surface * 19.0, seed * 0.041 - phase * 2.3));
            float limb = clamp(1.0 - angle / radius, 0.0, 1.0);
            float core = 1.0 - smoothstep(radius * 0.97, radius * 1.03, angle);
            sky += plasma * (core * (0.52 + 0.35 * flicker + 0.24 * granules + 0.42 * sqrt(limb))
                + arc * (0.19 + 0.66 * swell) * flicker);
        }
        sky += plasma * corona * mix(0.24 + swell * 0.43, 0.09, collapse);
        return sky;
    }

    float ignition = exp(-wave * 10.0);
    vec3 noisePoint = ray * 31.0 + vec3(seed * 0.021, -wave * 2.0, 0.0);
    float turbulence = skyNoise(noisePoint);
    float filaments = skyNoise(noisePoint * 2.4 - vec3(0.0, wave * 4.1, 0.0));
    float radius = 0.018 + pow(wave, 0.86) * 3.58;
    float offset = angle - radius + (turbulence - 0.5) * (0.025 + 0.095 * wave);
    float rim = exp(-abs(offset) * 53.0);
    float bow = exp(-abs(offset) * 9.0);
    float ejecta = (0.21 + 0.79 * filaments) * exp(-abs(offset + 0.15) * 10.0);
    float secondary = exp(-abs(offset + 0.37 + 0.10 * turbulence) * 21.0);
    float inside = 1.0 - smoothstep(-0.23, 0.05, offset);
    sky *= 0.24;
    sky += vec3(0.89, 0.91, 1.0) * ignition * (0.17 + 2.6 * exp(-angle * 11.0));
    sky += rim * vec3(1.0, 0.94, 0.83) * 1.24 + bow * vec3(0.26, 0.31, 0.87);
    sky += ejecta * vec3(0.67, 0.25, 0.52) + secondary * vec3(0.21, 0.46, 0.76);
    sky += inside * vec3(0.24, 0.28, 0.58);
    sky += smoothstep(0.72, 1.0, wave) * vec3(0.76, 0.77, 0.88);
    return sky;
}

vec3 novaRemnant(vec3 ray, float seed, float flash) {
    if (seed <= 0.0) return vec3(0.0);
    float azimuth = 6.2831853 * fract(seed * 0.618034);
    vec3 center = normalize(vec3(cos(azimuth), 0.43, sin(azimuth)));
    float angle = acos(clamp(dot(ray, center), -1.0, 1.0));
    if (angle > 0.25 + 0.30 * flash) return vec3(0.0);
    float turbulence = skyNoise(ray * 43.0 + seed * 0.031);
    float strands = skyNoise(ray * 114.0 + seed * 0.057);
    float radius = angle + (turbulence - 0.5) * 0.074;
    float shell = exp(-abs(radius - 0.093) * 27.0) * (0.18 + 0.82 * strands * strands);
    float inner = exp(-angle * 23.0) * (0.2 + 0.8 * turbulence);
    vec3 color = mix(vec3(0.20, 0.50, 0.96), vec3(0.93, 0.29, 0.42), turbulence);
    return color * (shell * 0.60 + inner * 0.27)
        + vec3(0.74, 0.85, 1.0) * flash * (2.4 * exp(-17.0 * angle) + 0.80 * exp(-6.0 * angle));
}

void main() {
#ifdef SPACE
    vec3 direction = normalize(mat3(TextureMat) * faceDirection);
    vec4 sky = ColorModulator;
    vec3 radiance = sky.w < 0.0 ? expeditionSky(direction, sky.x, -sky.w - 1.0) :
        proceduralNightSky(direction, sky.x) * sky.y + novaRemnant(direction, sky.z, sky.w);
    fragColor = vec4(radiance, 1.0);
#elif defined(SUN_GLOW)
    vec3 ray = normalize(faceDirection);
    float spread = 0.012 + 1.35 * ColorModulator.x;
    float separation = max(0.0, 1.0 - dot(ray, normalize(ModelOffset)));
    float angle = separation / (spread * spread);
    float exposure = ColorModulator.y;
    float light = (0.58 + 0.65 * exposure) * exp(-angle) + 0.12 * exp(-0.22 * angle);
    light = max(light, 0.20 * exposure) * ColorModulator.z;
    fragColor = vec4(vec3(1.0, 0.77, 0.38) * light, 0.0);
#else
    vec3 view = normalize(faceDirection);
    vec3 direction = mat3(TextureMat) * view;
    vec3 camera = TextureMat[3].xyz;
    float edge = ColorModulator.y;
    float TOP = TextureMat[2].w;
    float SCALE_HEIGHT = TOP * (48.0 / 256.0);
    uint rgb = uint(TextureMat[0].w);
    vec3 tint = vec3((rgb >> 16u) & 255u, (rgb >> 8u) & 255u, rgb & 255u) / 255.0;
    float inner = ColorModulator.x - edge;
    vec2 interval = atmosphereInterval(camera, direction, ColorModulator.x + TOP);
    vec2 core = atmosphereInterval(camera, direction, inner);
    if (core.x > interval.x && core.y > core.x) {
        interval.y = min(interval.y, core.x);
    }
    float span = interval.y - interval.x;
    if (span <= 0.0) {
        fragColor = vec4(0.0);
        return;
    }
    float starMax = length(ModelOffset);
    vec3 sun = ModelOffset / max(starMax, 0.01);
    // The fog values of vanilla belong to the camera and change with the face under it, so they turn into the same
    // value for the whole planet as the camera rises.
    float skyEnd = mix(FogSkyEnd, ColorModulator.w, ColorModulator.z);
    float fogAlpha = mix(FogColor.a, 1.0, ColorModulator.z);
    vec3 sunMotion = cross(AXIS, sun);

    // The fog color of vanilla at the camera has extra tints, such as the blend toward the sky at a short render
    // distance, which also go onto the fog of the other times.
    // From orbit it goes away: the fog of vanilla then belongs to one face and would tint the whole planet with it.
    vec3 fogTint = (FogColor.rgb - texture(Sampler0, vec2(TextureMat[3].w * INV_DAY, 0.5)).rgb) * (1.0 - ColorModulator.z);

    vec3 q0 = camera - clamp(camera, -inner, inner);
    float ground = min(-48.0, length(q0) - edge - 16.0);

    float transmittance = 1.0;
    float starlight = 0.0;
    vec3 color = vec3(0.0);
    float previous = interval.x;
    // Each pixel takes its samples at a different place in the steps, so the long far steps show as fine noise, not
    // as rings.
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    float topDensity = exp(-TOP / SCALE_HEIGHT);
    for (int i = 1; i <= STEPS; i++) {
        // Short steps near the camera, where the air is thick and the colors change.
        float f = float(i) / float(STEPS);
        float distance = interval.x + span * f * f;
        float step = distance - previous;
        vec3 p = camera + direction * (previous + jitter * step);
        previous = distance;

        vec3 q = p - clamp(p, -inner, inner);
        float r = length(q);
        float height = r - edge;
        if (height >= TOP) {
            continue;
        }
        float opacity = 1.0;
        if (height >= ground) {
            // The density goes to zero at the top, so the end of the air has no edge.
            float density = (exp(-max(height, 0.0) / SCALE_HEIGHT) - topDensity) / (1.0 - topDensity);
            opacity = 1.0 - exp(-DENSITY * TextureMat[1].w * density * step);
        }
        vec3 normal = r > 0.0 ? q / r : vec3(0.0, 1.0, 0.0);

        // The local time is the vanilla time with the same height of the sun over this bit of air.
        float solarElevation = dot(sun, normal);
        float rise = acos(clamp(solarElevation / SUN_REACH, -1.0, 1.0)) / PI * 12000.0;
        float ticks = dot(sunMotion, normal) >= 0.0 ? 6000.0 - rise : 6000.0 + rise;
        vec4 sky = texture(Sampler0, vec2(ticks / DAY, 1.0 / 6.0));
        vec3 fog = texture(Sampler0, vec2(ticks / DAY, 0.5)).rgb;
        // Vanilla tints the fog with the glow by how much the view looks toward the sun along the horizon. Here that
        // is the horizon of the surface under this bit of air.
        vec4 glow = texture(Sampler0, vec2(ticks / DAY, 5.0 / 6.0));
        vec3 sunAlong = sun - normal * solarElevation;
        float toSun = dot(sunAlong, sunAlong) > 1.0E-8 ? max(dot(direction, normalize(sunAlong)), 0.0) : 0.0;
        fog = max(mix(fog, glow.rgb, toSun * glow.a) + fogTint, 0.0);
        // Vanilla draws the sky as a disc 16 blocks over the camera, faded into the fog by distance, so the sky turns
        // to fog toward the horizon. Here the horizon is that of the surface under this bit of air, so the haze bends
        // over the edges with the air.
        float elevation = dot(direction, normal);
        float haze = elevation <= 0.0 ? 1.0 : clamp(16.0 / (elevation * skyEnd), 0.0, 1.0);
        vec3 air = mix(sky.rgb, fog, haze * fogAlpha) * tint;

        float weight = transmittance * opacity;
        color += weight * air;
        starlight += weight * sky.a * invStarMax;
        transmittance -= weight;
        if (transmittance <= MIN_TRANSMITTANCE) {
            break;
        }
    }
    // The stars under the air were drawn at the brightest of the day. The alpha dims them to the vanilla brightness of
    // the air they shine through, and leaves them full in space.
    fragColor = vec4(color, 1.0 - transmittance - starlight);
#endif
}
