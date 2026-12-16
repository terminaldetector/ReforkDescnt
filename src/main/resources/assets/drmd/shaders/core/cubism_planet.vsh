#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 EarthEye;
uniform vec2 EarthChart;
uniform sampler2D EarthSurvey;
out vec3 surfacePoint;
out vec3 radial;
out vec3 toEye;
out vec3 albedo;

// Same signed slots as PlanetSurveyTiles. Validate every corner independently
// so an unknown neighbour cannot leak the previous owner of a texture slot.
float altitude(ivec2 cell, int tag, float fallback) {
    ivec2 tile = cell >> 5;
    ivec2 key = tile + ivec2(1027 * tag, 0);
    ivec2 slot = (key & ivec2(15)) * ivec2(32,75);
    ivec4 bytes = ivec4(texelFetch(EarthSurvey,slot+ivec2(0,42),0)*255.0+0.5);
    if (any(notEqual(key,bytes.xz + bytes.yw*256 - ivec2(32768)))) return fallback;
    vec4 h = texelFetch(EarthSurvey,slot+(cell & ivec2(31))+ivec2(0,43),0);
    if (h.a < 0.5) return fallback;
    return (dot(floor(h.rg*255.0+0.5),vec2(1.0,256.0))-32768.0)*0.25;
}

vec3 surveyed(vec3 p) {
    float distanceToEye = distance(p,EarthEye);
    if (distanceToEye >= 2048.0) return p;
    vec3 a=abs(p);
    int axis = a.x >= a.y && a.x >= a.z ? 0 : (a.y >= a.z ? 1 : 2);
    int tag = int(EarthChart.y) + 2*axis + (p[axis] < 0.0 ? 1 : 0);
    vec2 uv = axis == 0 ? p.yz : (axis == 1 ? p.xz : p.xy);
    vec2 cell = uv/16.0 - 0.5;
    ivec2 base = ivec2(floor(cell));
    vec2 t = fract(cell);
    float h = length(p)-EarthChart.x;
    float low = mix(altitude(base,tag,h), altitude(base+ivec2(1,0),tag,h), t.x);
    float high = mix(altitude(base+ivec2(0,1),tag,h), altitude(base+ivec2(1),tag,h), t.x);
    float change = (mix(low,high,t.y)-h)*(1.0-smoothstep(768.0,2048.0,distanceToEye));
    // Move only the outward coordinate. UV stays fixed even on a steep face.
    float lengthNow = h+EarthChart.x;
    float w = sqrt(max(0.0,p[axis]*p[axis]+change*(2.0*lengthNow+change)));
    p[axis] = sign(p[axis])*w;
    return p;
}

void main() {
    vec3 point = surveyed(Position);
    vec3 delta = point - EarthEye;
    vec4 clip = ProjMat * ModelViewMat * vec4(delta, 1.0);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
    surfacePoint = point;
    radial = normalize(point);
    toEye = -delta;
    albedo = Color.rgb;
}
