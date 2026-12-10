#version 150

in vec3 ray;
uniform vec3 CenterDelta;
uniform int Wireframe;
uniform vec3 ShellTerms;
uniform vec3 SunAndAlpha;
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
        fragColor = vec4(Regolith, SunAndAlpha.z * (1.0 - smoothstep(0.45, 1.25, ink)));
        return;
    }
    vec3 material = mix(Stone, normal.y > 0.0 ? Regolith : Underside, abs(normal.y));
    float light = 0.25 + 0.75 * max(0.0, dot(normal.xy, SunAndAlpha.xy));
    fragColor = vec4(material * light, SunAndAlpha.z);
}
