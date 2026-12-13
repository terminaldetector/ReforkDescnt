#version 150

in vec3 ray;
uniform vec3 CenterDelta;
uniform int Wireframe;
uniform vec3 ShellTerms;
uniform vec4 SunAndAlpha;
uniform vec2 LunarAir;
uniform vec3 Regolith;
uniform vec3 Stone;
uniform vec3 Underside;
uniform vec4 Handoff;
uniform vec4 Rows0;
uniform vec3 Rows1;
out vec4 fragColor;

bool hasLocalSurface(vec3 hit) {
    if (Handoff.z < 0.0) return false;
    vec2 uv = Handoff.z == 0.0 ? hit.yz : Handoff.z == 1.0 ? hit.xz : hit.xy;
    ivec2 tile = ivec2(floor((uv - Handoff.xy) / 16.0));
    if (any(lessThan(tile, ivec2(0))) || any(greaterThanEqual(tile, ivec2(7)))) return false;
    int row = tile.y < 4 ? int(Rows0[tile.y]) : int(Rows1[tile.y - 4]);
    return (row & (1 << tile.x)) != 0;
}

// Fixed mottling of the material, evaluated on the body normal, never screen UVs.
float hash3(vec3 p) {
    p = fract(p * vec3(.1031, .1030, .0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float stoneNoise(vec3 p) {
    vec3 i = floor(p);
    vec3 w = fract(p);
    w = w * w * (3.0 - 2.0 * w);
    vec3 x = vec3(1,0,0), y = vec3(0,1,0), z = vec3(0,0,1);
    return mix(mix(mix(hash3(i), hash3(i+x), w.x), mix(hash3(i+y), hash3(i+x+y), w.x), w.y),
               mix(mix(hash3(i+z), hash3(i+x+z), w.x), mix(hash3(i+y+z), hash3(i+x+y+z), w.x), w.y), w.z);
}

// Sample cross sections through irregular impact basins in a 3D lattice. Each
// basin fits inside its cell so the projected outlines never break at a seam.
float impact(vec3 p, float footprint) {
    vec3 cell = floor(p);
    float seed = hash3(cell);
    vec3 center = vec3(seed, hash3(cell + 19.3), hash3(cell - 7.6)) * .32 + .34;
    float radius = .1 + .19 * hash3(cell + 8.9);
    float r = length(fract(p) - center) / radius;
    float fade = 1.0 - smoothstep(.1, .65, footprint / radius);
    float bowl = 1.0 - smoothstep(.55, .94, r);
    float rim = 1.0 - smoothstep(.0, .16, abs(r - .93));
    return fade * (.22 * rim - .17 * bowl);
}

float groundTone(vec3 n) {
    float mare = stoneNoise(n * 5.5 + 8.0);
    float detail = stoneNoise(n * 23.0);
    float variation = 0.69 + 0.43 * smoothstep(.30, .66, mare + .23 * (detail - .5));
    float footprint = length(fwidth(n));
    float marks = impact(n * 12.0, footprint * 12.0);
    if (footprint < .006) marks += .78 * impact(n * 31.0, footprint * 31.0);
    return variation + .20 * (detail - .5) + marks;
}

void main() {
    vec3 direction = normalize(ray);
    float toward = dot(direction, CenterDelta);
    float discriminant = toward * toward - ShellTerms.x;
    if (toward <= 0.0 || discriminant < 0.0) discard;
    // The outside root in this form retains precision as the pilot skims the surface.
    float distance = ShellTerms.x / (toward + sqrt(discriminant));
    vec3 hit = direction * distance;
    if (distance < Handoff.w && hasLocalSurface(hit)) discard;
    vec3 normal = normalize(hit - CenterDelta);
    if (Wireframe != 0) {
        // World-fixed meridians and parallels. Convert angular spacing to pixel distance across the limb.
        const float pi = 3.14159265;
        vec2 grid = vec2(atan(normal.z, normal.x), asin(clamp(normal.y, -1.0, 1.0))) * (12.0 / pi);
        vec2 line = abs(fract(grid + 0.5) - 0.5) / max(fwidth(grid), vec2(0.0001));
        float limb = abs(dot(normal, direction));
        float ink = min(min(line.x, line.y), limb / max(fwidth(limb), 0.0001));
        if (ink > 1.25) discard;
        fragColor = vec4(Regolith, SunAndAlpha.w * (1.0 - smoothstep(0.45, 1.25, ink)));
        return;
    }
    vec3 material = mix(Stone, normal.y > 0.0 ? Regolith : Underside, abs(normal.y));
    // At +5000 the nearby body spans over 120 degrees. True normals then show
    // less than a third of the near hemisphere, hiding both crescents. For
    // the far view evaluate the same world-space light on the apparent disc.
    // Fade into the physical normals near landing. Material stays on the rock.
    vec3 front = -normalize(CenterDelta);
    float axial = -dot(direction, front);
    vec3 transverse = (direction + axial * front) * (ShellTerms.y / (ShellTerms.z * max(axial, 1e-6)));
    vec3 phaseNormal = transverse + front * sqrt(max(0.0, 1.0 - dot(transverse, transverse)));
    float altitude = ShellTerms.x / (length(CenterDelta) * (1.0 + ShellTerms.z));
    vec3 litNormal = normalize(mix(normal, phaseNormal, smoothstep(1024.0, 4608.0, altitude)));
    float incidence = dot(litNormal, SunAndAlpha.xyz);
    float edge = max(0.006, fwidth(incidence));
    float lit = smoothstep(-edge, edge, incidence);
    // Extinction belongs to the observer's air column. Shadow hides stars in
    // vacuum but lets the blue sky through below the atmosphere.
    float alpha = SunAndAlpha.w * mix(LunarAir.y, 1.0, lit);
    if (alpha < 0.0039) discard;
    float albedo = groundTone(normal);
    float diffuse = sqrt(max(0.0, incidence));
    vec3 rock = material * albedo;
    vec3 radiance = rock * (0.12 + 1.36 * diffuse);
    vec3 scattered = vec3(0.59, 0.75, 0.97) + rock * (0.38 * diffuse);
    fragColor = vec4(mix(radiance, scattered, LunarAir.x), alpha);
}
