#version 150

in vec3 localPoint;
flat in vec4 material;
uniform vec4 ColorModulator;
uniform vec3 LocalEye;
uniform vec4 Globe;
uniform vec4 Moon;
uniform vec2 MoonTerms;
uniform vec4 Sun;
// xyz = minimum section corner in model space. w = detailed / distant / preparing.
uniform vec4 SectionBase;
uniform float SectionRows[90];
bool ownsSection(vec3 point) {
    ivec3 tile = ivec3(floor((point-SectionBase.xyz)/16.0));
    if (any(lessThan(tile,ivec3(0))) || any(greaterThanEqual(tile,ivec3(19,10,9)))) return false;
    int row = int(SectionRows[tile.y*9+tile.z]);
    return (row & (1 << tile.x)) != 0;
}
out vec4 fragColor;

bool crossesMoon(vec3 ray) {
    vec3 origin = LocalEye - Moon.xyz;
    vec3 safeRay = mix(vec3(0.00001),ray,greaterThan(abs(ray),vec3(0.00001)));
    vec3 halfSize = vec3(Moon.w, MoonTerms.x, Moon.w);
    vec3 a = (-halfSize - origin) / safeRay;
    vec3 b = ( halfSize - origin) / safeRay;
    vec3 lo = min(a,b), hi = max(a,b);
    float start = max(0.0, max(lo.x, max(lo.y, lo.z)));
    float end = min(1.0, min(hi.x, min(hi.y, hi.z)));
    if (start >= end) return false;
    if (MoonTerms.y <= 0.0) return true;
    // Nearest point on the part of the segment inside the projected lunar box.
    float t = clamp(-dot(origin, ray) / max(dot(ray, ray), .001), start, end);
    vec3 nearest = origin + ray * t;
    return dot(nearest, nearest) < MoonTerms.y * MoonTerms.y;
}

void main() {
    vec3 normal = normalize(cross(dFdx(localPoint), dFdy(localPoint)));
    vec3 ray = localPoint - LocalEye;
    float d = length(ray);
    // The very first fragment of a native block may not exist until the section
    // has a mesh. Never fade out solely on distance, or deep holes open on arrival.
    float opacity=1.0;
    if (SectionBase.w!=0.0 && d<Sun.w && ownsSection(localPoint-normal*.03125)) {
        opacity=smoothstep(.72*Sun.w,Sun.w,d);
        if (opacity<=0.0) discard;
    }
    if (Globe.w > 0.0) {
        vec3 eye = LocalEye + Globe.xyz;
        float u = clamp(-dot(eye, ray) / (d*d), 0.0, 1.0);
        vec3 nearest = eye + u * ray;
        if (u > 0.0 && length(nearest) < min(Globe.w,length(eye))) discard;
    }
    if (Moon.w > 0.0 && crossesMoon(ray)) discard;

    float day = smoothstep(-.16,.22,Sun.y);
    float diffuse = max(dot(normal,Sun.xyz),0.0);
    float illuminated = .23 + day * (.40 + .42 * diffuse);
    vec3 surface = material.rgb * illuminated;
    if (material.a < .5) surface = material.rgb;
    fragColor = vec4(surface, opacity) * ColorModulator;
}
