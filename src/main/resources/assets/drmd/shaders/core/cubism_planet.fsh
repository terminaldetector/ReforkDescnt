#version 150

in vec2 surfaceXZ;
in vec3 radial;
uniform sampler2D EarthSurvey;
in vec3 toEye;
in vec3 albedo;
uniform vec3 EarthSun;
uniform vec4 ColorModulator;
out vec4 fragColor;

// PlanetSurveyTiles packs a 32x32 observed tile, its 8x8 mip and one key row.
// Integer coordinates remain anchored to the source world during roll and translation.
vec3 measuredSurface(vec3 normal) {
    vec2 width = fwidth(surfaceXZ);
    float footprint = max(width.x, width.y);
    // The heightfield describes the top hemisphere only. A column must never
    // appear on the far side of the planet at the same XZ coordinates.
    if (normal.y <= 0.0 || footprint > 320.0) return albedo;
    ivec2 key = ivec2(floor(surfaceXZ / 512.0));
    ivec2 slot = (key & ivec2(15)) * ivec2(32, 41);
    ivec4 bytes = ivec4(texelFetch(EarthSurvey, slot + ivec2(0,40), 0) * 255.0 + 0.5);
    ivec2 stored = bytes.xz + bytes.yw * 256 - ivec2(32768);
    if (any(notEqual(key, stored))) return albedo;

    ivec2 cell = ivec2(floor(surfaceXZ / 16.0)) - key * 32;
    vec4 fine = texelFetch(EarthSurvey, slot + cell, 0);
    vec4 coarse = texelFetch(EarthSurvey, slot + ivec2(0,32) + cell / 4, 0);
    vec3 observed = mix(mix(albedo, fine.rgb, fine.a), mix(albedo, coarse.rgb, coarse.a),
                        smoothstep(16.0, 48.0, footprint));
    return mix(observed, albedo, smoothstep(96.0, 320.0, footprint));
}

void main() {
    vec3 n = normalize(radial);
    float cosine = dot(n, EarthSun);
    float day = smoothstep(-0.16, 0.22, cosine);
    float limb = pow(1.0 - clamp(dot(n, normalize(toEye)), 0.0, 1.0), 3.0);
    vec3 surface = measuredSurface(n) * (0.12 + 0.88 * day * (0.5 + 0.5 * max(0.0, cosine)));
    vec3 air = vec3(0.22, 0.51, 0.93) * limb * (0.12 + 0.65 * day);
    fragColor = vec4(surface + air, 1.0) * ColorModulator;
}
