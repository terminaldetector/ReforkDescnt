#version 150

in vec3 ray;
uniform vec3 CenterDelta;
uniform int Wireframe;
uniform vec3 ShellTerms;
// Half-width, physical distance and half-height. Width zero means a pure sphere.
uniform vec3 CubeTerms;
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

// Fixed mottling of the material, evaluated in body coordinates, never screen UVs.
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

// A few large impacts survive minification at ground level. The floor, raised
// rim and ejecta are fixed in lunar coordinates. Only the wall lighting changes.
float crater(vec3 n, vec3 centre, float radius, float footprint) {
    vec3 q = (n - centre) / radius;
    float d = length(q);
    float blur = clamp(footprint / radius, .045, .75);
    float floorMask = 1.0 - smoothstep(.62 - blur, .90 + blur, d);
    float wall = 1.0 - smoothstep(.06, .18 + blur, abs(d - .91));
    float light = clamp(dot(q, SunAndAlpha.xyz), -1.0, 1.0);
    float ejecta = 1.0 - smoothstep(.95, 1.65, d);
    return (1.0 - smoothstep(.4, .95, blur)) *
           (ejecta * .08 + wall * (.32 - .19 * light) - floorMask * (.25 + .15 * light));
}

float groundTone(vec3 n) {
    float footprint = length(fwidth(n));
    float mare = stoneNoise(n * 4.5 + 8.0);
    float detail = stoneNoise(n * 23.0) - .5;
    float variation = .55 + .56 * smoothstep(.33, .61, mare + .25 * detail);
    float marks = impact(n * 9.0, footprint * 9.0);
    if (footprint < .006) marks += .78 * impact(n * 31.0, footprint * 31.0);
    marks += crater(n, normalize(vec3(-.62,-.66, .43)), .155, footprint);
    marks += crater(n, normalize(vec3( .24,-.95,-.19)), .106, footprint);
    marks += crater(n, normalize(vec3(-.92, .22,-.23)), .124, footprint);
    // Only resolve these smaller ridges during approach. Fade each octave
    // before it can alias as the pilot turns towards a grazing surface.
    if (footprint < .006) {
        float ridges = abs(stoneNoise(n * 113.0) - .5) - .15;
        marks += .53 * ridges * (1.0 - smoothstep(.001, .006, footprint));
    }
    if (footprint < .0012) {
        float dust = stoneNoise(n * 583.0) - .5;
        marks += .30 * dust * (1.0 - smoothstep(.00025, .0012, footprint));
    }
    return clamp(variation + .31 * detail + marks, .25, 1.37);
}

void main() {
    vec3 direction = normalize(ray);
    float toward = dot(direction, CenterDelta);
    // A half-million block baseline makes two squared world distances nearly equal.
    // Compute the impact parameter in camera space instead of cancelling their high bits.
    float shellRadius = ShellTerms.z * length(CenterDelta);
    vec3 perpendicular = cross(direction, CenterDelta);
    float discriminant = shellRadius * shellRadius - dot(perpendicular, perpendicular);
    if (discriminant < 0.0 || (toward <= 0.0 && ShellTerms.x > 0.0)) discard;
    float farRoot = toward + sqrt(discriminant);
    float distance = ShellTerms.x <= 0.0 ? 0.0 : ShellTerms.x / farRoot;
    vec3 face = vec3(0);
    if (CubeTerms.x > 0.0) {
        // The projected sphere intersects the real Moon bounds. The visible area
        // grows continuously from a circle into a cube with all six sides.
        vec3 d = mix(vec3(1e-12), direction, greaterThan(abs(direction),vec3(1e-12)));
        vec3 a = (CenterDelta - CubeTerms.xzx) / d;
        vec3 b = (CenterDelta + CubeTerms.xzx) / d;
        vec3 entry = min(a,b), exitPlane = max(a,b);
        float nearBox = max(entry.x,max(entry.y,entry.z));
        float farBox = min(exitPlane.x,min(exitPlane.y,exitPlane.z));
        if (max(distance,nearBox) >= min(farRoot,farBox)) discard;
        if (nearBox >= distance) {
            distance = nearBox;
            face = -sign(d) * step(vec3(nearBox),entry);
        }
    }
    vec3 hit = direction * distance;
    if (distance < Handoff.w && hasLocalSurface(hit)) discard;
    vec3 rockUV = normalize(hit - CenterDelta);
    vec3 normal = dot(face,face) > .5 ? normalize(face) : rockUV;
    if (Wireframe != 0) {
        // World-fixed meridians and parallels. Convert angular spacing to pixel distance across the limb.
        const float pi = 3.14159265;
        vec2 grid = vec2(atan(rockUV.z, rockUV.x), asin(clamp(rockUV.y, -1.0, 1.0))) * (12.0 / pi);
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
    if (CubeTerms.x > 0.0 && dot(face,face) > .5) {
        // The circumsphere encloses all corners, but a phase belongs to the visible face.
        // Project its two world-fixed coordinates onto a hemisphere so crescents reach the rim.
        vec3 local = clamp((hit - CenterDelta) / CubeTerms.xzx, -1.0, 1.0);
        vec3 planar = local - face * dot(local,face);
        vec3 disk = planar * sqrt(max(vec3(0.0), 1.0 - .5 * (dot(planar,planar) - planar*planar)));
        phaseNormal = disk + face * sqrt(max(0.0, 1.0 - dot(disk,disk)));
        // The launch site lies west of the sublunar point. Align the hemisphere
        // with the sightline so a new moon has no sunlit seam along one edge.
        vec3 axis = cross(face, front);
        vec3 sweep = cross(axis, phaseNormal);
        phaseNormal += sweep + cross(axis, sweep) / max(0.001, 1.0 + dot(face, front));
    }
    // Distance from the circumsphere becomes negative before reaching a cube
    // face. Use the true gap there so lighting follows the camera continuously.
    float altitude = CubeTerms.x > 0.0 ? CubeTerms.y :
                     max(0.0, ShellTerms.x / (length(CenterDelta) * (1.0 + ShellTerms.z)));
    // Use the same radial terminator as the local lunar lightmap on each flat cube face.
    vec3 litNormal = normalize(mix(CubeTerms.x > 0.0 ? rockUV : normal, phaseNormal, smoothstep(1024.0, 4608.0, altitude)));
    float incidence = dot(litNormal, SunAndAlpha.xyz);
    float edge = max(0.006, fwidth(incidence));
    float lit = smoothstep(-edge, edge, incidence);
    // Extinction belongs to the observer's air column. Shadow hides stars in
    // vacuum but lets the blue sky through below the atmosphere.
    float alpha = SunAndAlpha.w * mix(LunarAir.y, 1.0, lit);
    if (alpha < 0.0039) discard;
    // A normalized direction projects an entire thin legacy slab into one
    // equatorial texel and streaks radially. Keep the same 3D texture on all
    // planes, with a continuous scale where the shell first touches the box.
    float scale = CubeTerms.x > 0.0 ? min(shellRadius, CubeTerms.x) : shellRadius;
    float albedo = groundTone((hit - CenterDelta) / scale);
    float diffuse = sqrt(max(0.0, incidence));
    vec3 rock = material * albedo;
    vec3 radiance = rock * (0.12 + 1.36 * diffuse);
    vec3 scattered = vec3(.49, .66, .86) + rock * (.72 * diffuse);
    if (CubeTerms.x > 0.0) {
        // The near pass cuts loaded terrain out of its planar proxy below 192 blocks.
        vec3 local = material * (.25 + .75 * max(0.0,dot(normal, SunAndAlpha.xyz)));
        radiance = mix(local, radiance, smoothstep(192.0, 640.0, CubeTerms.y));
    }
    fragColor = vec4(mix(radiance, scattered, LunarAir.x), alpha);
}
