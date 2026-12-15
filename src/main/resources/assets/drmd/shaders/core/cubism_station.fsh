#version 150

in vec3 localPoint;
flat in vec4 material;
uniform vec4 ColorModulator;
uniform vec3 LocalEye;
uniform vec4 Globe;
uniform vec4 Moon;
uniform vec4 Sun;
out vec4 fragColor;

bool crossesMoon(vec3 ray) {
    vec3 origin = LocalEye - Moon.xyz;
    vec3 safeRay = mix(vec3(0.00001),ray,greaterThan(abs(ray),vec3(0.00001)));
    vec3 a = (-Moon.w - origin) / safeRay;
    vec3 b = ( Moon.w - origin) / safeRay;
    vec3 lo = min(a,b), hi = max(a,b);
    return max(0.0,max(lo.x,max(lo.y,lo.z))) < min(1.0,min(hi.x,min(hi.y,hi.z)));
}

void main() {
    vec3 normal = normalize(cross(dFdx(localPoint), dFdy(localPoint)));
    vec3 ray = localPoint - LocalEye;
    float d = length(ray);
    if (d <= Sun.w * .6) discard;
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
    fragColor = vec4(surface, smoothstep(Sun.w * .6, Sun.w, d)) * ColorModulator;
}
