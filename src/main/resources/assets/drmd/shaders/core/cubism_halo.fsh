#version 150

in vec3 eyeRay;
flat in vec4 material;
uniform vec3 EarthEye;
uniform vec3 EarthSun;
uniform vec4 Dimensions;
uniform vec4 ColorModulator;
out vec4 fragColor;

// Same 64 x 128 damage cells, surviving trusses and angular chart as EarthHalo.intact.
bool breached(int u, int v, int sector) {
    if (abs(u) <= 36 || float(abs(u)) >= Dimensions.z - 12.0 || (v & 127) < 12 || (u & 63) < 6) return false;
    uint k = uint(u >> 6) * 0x5bd1e995u + uint(v >> 7) * 0x9e3779b9u + uint(sector) * 0x45d9f3bu;
    k ^= k >> 16u;
    k *= 0x7feb352du;
    return int((k ^ (k >> 15u)) & 15u) < ((sector & 1) == 0 ? 2 : 10);
}

void main() {
    vec3 point = EarthEye + eyeRay;
    float distance2 = max(dot(eyeRay, eyeRay), 0.0001);
    float footprint = max(length(dFdx(point)), length(dFdy(point)));
    // The original Cubism globe is drawn at clear depth. Occlude each far-side pixel against
    // the finite segment to its deck, keeping the near-side silhouette over the planet.
    float t = clamp(-dot(EarthEye, eyeRay) / distance2, 0.0, 1.0);
    vec3 closest = EarthEye + t * eyeRay;
    float earth = min(Dimensions.x, length(EarthEye));
    if (t > 0.0 && dot(closest, closest) < earth * earth) discard;
    float nearFade = smoothstep(0.62 * Dimensions.w, Dimensions.w, sqrt(distance2));
    if (nearFade <= 0.0) discard;
    float shadow = min(0.0, dot(point, EarthSun));
    float lit = smoothstep(Dimensions.x - 80.0, Dimensions.x + 80.0, length(point - EarthSun * shadow));
    float detail = 1.0 - smoothstep(16.0, 180.0, footprint);
    int kind = int(material.a * 255.0 + .5);
    vec3 body = material.rgb;
    float light = 0.0;
    if (kind == 1 || kind == 2 || kind == 6 || kind == 7) {
        bool under = kind > 5;
        if (under ? EarthEye.y >= -12.0 : EarthEye.y <= 1.0) discard;
        vec2 cell = floor(point.xz);
        const float stepAngle = 1.0471975512;
        int sector = int(mod(floor(atan(point.z,point.x)/stepAngle+.5),6.0));
        float angle = float(sector)*stepAngle;
        vec2 axis = vec2(cos(angle),sin(angle));
        vec2 offset = abs(cell - round(axis * Dimensions.y));
        int u = int(length(cell)) - int(Dimensions.y);
        int v = int(floor(dot(cell,vec2(-axis.y,axis.x))));
        float d = float(abs(u));
        bool hub = max(offset.x,offset.y) <= 192.0;
        if (!hub && footprint < 96.0 && breached(u,v,sector)) discard;
        float beam = max(1.0, footprint * .55);
        float spine = 1.0 - smoothstep(3.0 - beam, 3.0 + beam, d);
        float rim = smoothstep(Dimensions.z - 12.0 - beam, Dimensions.z - 12.0 + beam, d);
        if (under) body *= .46;
        else if (!hub) {
            if (((u ^ v) & 32) != 0) body = mix(body, vec3(.70,.39,.24), detail);
            if ((v & 63) < 5 || (u & 63) < 4) body = mix(body,vec3(.84,.87,.91),detail);
            if (abs(u) < 36) body = mix(body,vec3(.14,.28,.26),detail);
            body = mix(body,vec3(.93,.66,.08),rim*detail);
        }
        light = mix(.10, max(.35 * rim, spine * .85), detail);
    } else if (kind == 3) {
        light = .35;
    } else if (kind == 5) {
        light = 1.0;
    } else {
        light = detail * .32 * (1.0 - smoothstep(1.0, 4.0, abs(mod(point.y, 16.0) - 8.0)));
    }
    vec3 surface = body * (.18 + lit * (.52 + .30 * abs(EarthSun.y)));
    fragColor = vec4(surface + light * vec3(.14,.83,1.0), nearFade) * ColorModulator;
}
