#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform int FogShape;

flat in vec3 localEye;
flat in vec4 clipEye;
flat in ivec2 page;
flat in vec4 sprite;
flat in vec2 cutOrigin;
flat in vec4 light;
in vec3 ray;
in vec4 clipExit;

out vec4 fragColor;

float maxAxis(vec3 v) { return max(v.x, max(v.y, v.z)); }
float minAxis(vec3 v) { return min(v.x, min(v.y, v.z)); }

vec3 face(vec3 times, float t, vec3 stepDir) {
    if (times.x == t) return vec3(-stepDir.x, 0, 0);
    if (times.y == t) return vec3(0, -stepDir.y, 0);
    return vec3(0, 0, -stepDir.z);
}

// Enter the half-open quarter cell on the far side of the crossed plane. At an
// exact boundary a negative ray enters the lower cell. Parallel axes choose the
// positive side, matching the server's RigidCellShape raycast.
vec3 enteredCell(float t, bvec3 positive) {
    vec3 p = (localEye + ray * t) * 4.0;
    return mix(ceil(p) - 1.0, floor(p), positive);
}

uint readMask(int offset) {
    uvec4 b = uvec4(round(texelFetch(Sampler1, page + ivec2(offset, 0), 0) * 255.0));
    return b.x | (b.y << 8) | (b.z << 16) | (b.w << 24);
}

// Ray parameter 0 is the eye, 1 the interpolated back face of the proxy.
// Each step crosses at least one grid plane, including when skipping an octant.
bool traceCell(float nearT, out float t, out vec3 normal) {
    bvec3 positive = greaterThanEqual(ray, vec3(0));
    vec3 stepDir = mix(vec3(-1), vec3(1), positive);
    bvec3 parallel = equal(ray, vec3(0));
    vec3 inv = stepDir / max(abs(ray), vec3(1e-20));
    vec3 entry = (mix(vec3(1), vec3(0), positive) - localEye) * inv;
    vec3 leave = (mix(vec3(0), vec3(1), positive) - localEye) * inv;
    // A parallel ray lies on or within its slab since it ends on this cube.
    entry = mix(entry, vec3(-1e20), parallel);
    leave = mix(leave, vec3(1e20), parallel);
    float start = maxAxis(entry);
    float end = min(1.0, minAxis(leave));
    t = max(nearT, start);
    if (t >= end) return false;
    normal = face(entry, start, stepDir);

    uint octants = uint(round(texelFetch(Sampler1, page + ivec2(2, 0), 0).r * 255.0));
    if (octants == 0u) return false;
    uvec2 bits = uvec2(readMask(0), readMask(1));
    vec3 cell = clamp(enteredCell(t, positive), 0.0, 3.0);
    for (int i = 0; i < 10; ++i) {
        ivec3 c = ivec3(cell);
        int octant = (c.y >> 1) * 4 + (c.z >> 1) * 2 + (c.x >> 1);
        bool skip = (octants & (1u << octant)) == 0u;
        vec3 lo = skip ? floor(cell * 0.5) * 2.0 : cell;
        vec3 hi = lo + (skip ? 2.0 : 1.0);
        vec3 boundary = mix(lo, hi, positive);
        vec3 times = mix((boundary * 0.25 - localEye) * inv, vec3(1e20), parallel);
        float nextT = minAxis(times);
        // A grazing corner has no interior interval. Never publish the depth of
        // a tangential neighbour merely because its occupancy bit is set.
        // Four FP32 epsilons cover independent interpolation and reciprocal
        // rounding at coincident X/Y/Z crossings. Never advance the ray by this amount.
        const float tie = 4.0 * 1.1920929e-7;
        if (!skip && min(nextT, end) > t * (1.0 + tie)) {
            int bit = c.y * 16 + c.z * 4 + c.x;
            if ((bits[bit >> 5] & (1u << (bit & 31))) != 0u) return true;
        }
        if (nextT >= end) return false;
        normal = face(times, nextT, stepDir);
        t = max(t, nextT);
        // A coarse step can cross a fine plane on a second axis. Update it
        // too, and cross all tied exit planes exactly without an epsilon.
        if (skip) cell = clamp(enteredCell(t, positive), lo, hi - 1.0);
        cell = mix(cell, mix(lo - 1.0, hi, positive), equal(times, vec3(nextT)));
    }
    return false;
}

void main() {
    // Evaluate derivatives before any divergent traversal or discard.
    vec3 dx = dFdx(ray);
    vec3 dy = dFdy(ray);
    vec4 delta = clipExit - clipEye;
    float nearT = max(0.0, -(clipEye.z + clipEye.w) / (delta.z + delta.w));
    float t;
    vec3 n;
    if (!traceCell(nearT, t, n)) discard;
    vec4 clip = clipEye + t * delta;
    if (clip.w <= 0.0 || clip.z > clip.w) discard;
    gl_FragDepth = gl_DepthRange.near + gl_DepthRange.diff * max(0.0, 0.5 * clip.z / clip.w + 0.5);

    vec3 hit = t * ray;
    vec3 p = localEye + hit;
    // Project like Minecraft's cube_all template, retaining the parent
    // block's texture phase across all microfaces, including exposed cuts.
    vec3 uAxis = n.x != 0.0 ? vec3(0, 0, -n.x) : vec3(n.z < 0.0 ? -1 : 1, 0, 0);
    vec3 vAxis = n.y != 0.0 ? vec3(0, 0, n.y) : vec3(0, -1, 0);
    mat3x2 uvBasis = transpose(mat2x3(uAxis, vAxis));
    vec2 uv = uvBasis * (p - 0.5) + 0.5;
    vec2 pixel = 1.0 / vec2(textureSize(Sampler0, 0));
    // The hit plane belongs to the quarter lattice. Snap only the material
    // decision, keeping true hit depth and gradients even at shallow angles.
    float plane = round(dot(abs(n), p) * 4.0);
    vec2 origin = cutOrigin.x >= 0.0 && plane > 0.0 && plane < 4.0 ? cutOrigin * pixel : sprite.xy;
    // Use gradients on the hit plane, not across discontinuous depth/UVs.
    vec3 slope = ray / dot(n, ray);
    vec2 du = uvBasis * (dx - slope * dot(n, dx)) * t;
    vec2 dv = uvBasis * (dy - slope * dot(n, dy)) * t;
    // A steep cut can project a pixel across the entire block. Do not
    // sample a mip coarser than a quarter of this sprite, or let the
    // bilinear footprint reach neighbouring tiles. The texel phase inside
    // the face is unchanged. Insets are in sprite pixels, not atlas UVs.
    vec2 px = du * sprite.zw, py = dv * sprite.zw;
    float footprint = max(length(px), length(py));
    float limit = max(1.0, 0.25 * min(sprite.z, sprite.w));
    float reduction = min(1.0, limit / max(footprint, 0.000001));
    float mip = ceil(log2(max(1.0, min(limit, footprint))));
    vec2 pad = min(vec2(0.5 * exp2(mip)), 0.5 * sprite.zw);
    vec2 atlasUv = origin + clamp(uv * sprite.zw, pad, sprite.zw-pad) * pixel;
    vec4 color = textureGrad(Sampler0, atlasUv, px * pixel * reduction, py * pixel * reduction) * light * ColorModulator;
    color.rgb *= n.y > 0.0 ? 1.0 : n.y < 0.0 ? 0.5 : n.x != 0.0 ? 0.6 : 0.8;
    fragColor = linear_fog(color, fog_distance(hit, FogShape), FogStart, FogEnd, FogColor);
}
