#version 150

in vec3 localPoint;
flat in vec4 material;
uniform vec4 ColorModulator;
uniform vec3 LocalEye;
uniform vec4 Globe;
uniform vec4 Moon;
uniform vec2 MoonTerms;
uniform vec3 Sun;
uniform vec4 Air;
uniform vec3 SectionBase;
uniform float SectionRows[228];
out vec4 fragColor;

bool nativeSection(vec3 p) {
    ivec3 t = ivec3(floor((p-SectionBase)/16.0));
    if (any(lessThan(t,ivec3(0))) || any(greaterThanEqual(t,ivec3(19,12,19)))) return false;
    return (int(SectionRows[t.y*19+t.z]) & (1 << t.x)) != 0;
}

bool behindMoon(vec3 ray) {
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

// Eight-block storeys use TechCity's parcel coordinates. Blend windows into
// their average radiance when a pixel covers several blocks, to avoid shimmer.
vec3 tower(ivec3 p, int tag, float light, float footprint, vec3 normal) {
    ivec2 grid = ivec2(floor(vec2(p.xz)/32.0));
    ivec2 uv = p.xz - 32*grid - 16;
    int side = min(abs(uv.x),abs(uv.y));
    int phase = p.y & 7;
    bool bevel = abs(normal.x)>.4 && abs(normal.z)>.4;
    vec3 glass = tag==2 ? vec3(.15,.36,.43) : vec3(.12,.19,.33);
    vec3 armor = vec3(.18,.19,.25);
    vec3 mean = mix(mix(glass,armor,.38)*light,material.rgb,.054);
    if (footprint>5.0) return mean;
    vec3 c;
    if (bevel) c = phase==6 ? material.rgb : vec3(.66,.71,.78)*light;
    else if (phase==0 || phase==7 || phase==1) c = armor*light;
    else if (side==7 && (tag==2 || uv.x>0)) c = phase<=4 ? material.rgb : vec3(.71,.15,.11)*light;
    else if ((side&3)==0) c = vec3(.19,.46,.47)*light;
    else if (phase==3 && ((uv.x+uv.y+grid.x*3+grid.y*5+(p.y>>3)*7)&7)<2) c = material.rgb;
    else c = glass*light;
    return mix(c,mean,smoothstep(.8,5.0,footprint));
}

void main() {
    vec3 dx = dFdx(localPoint), dy = dFdy(localPoint);
    vec3 normal = normalize(cross(dx,dy));
    vec3 interior = localPoint-normal*.03125;
    if (nativeSection(interior)) discard;
    vec3 ray = localPoint-LocalEye;
    vec3 eye = LocalEye+Globe.xyz;
    float t = clamp(-dot(eye,ray)/max(dot(ray,ray),.001),0.0,1.0);
    if (t>0.0 && length(eye+t*ray)<min(Globe.w,length(eye))) discard;
    if (Moon.w>0.0 && behindMoon(ray)) discard;

    float day = smoothstep(-.16,.22,Sun.y);
    float light = .19+day*(.41+.42*max(dot(normal,Sun),0.0));
    int tag = int(material.a*255.0+.5);
    vec3 c = material.rgb;
    if (tag==2 || tag==3) c = tower(ivec3(floor(interior)),tag,light,max(length(dx),length(dy)),normal);
    else if (tag!=1) c *= light;
    float haze = Air.a*(1.0-exp(-length(ray)*.00085));
    fragColor = vec4(mix(c,Air.rgb,haze),1.0)*ColorModulator;
}
