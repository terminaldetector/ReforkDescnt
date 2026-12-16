#version 150

in vec3 surfacePoint;
uniform vec2 EarthChart;
in vec3 radial;
uniform sampler2D EarthSurvey;
in vec3 toEye;
in vec3 albedo;
uniform vec3 EarthSun;
uniform vec4 ColorModulator;
out vec4 fragColor;

uniform sampler2D SurfaceAtlas;
uniform vec4 GrassDetail;
uniform vec4 SandDetail;
uniform vec4 RockDetail;
uniform vec4 IceDetail;
uniform vec4 WaterDetail;

// Preserve the survey albedo. Differences inside the live sprite remove the
// pack's base tint. Use integer addresses so neighbours never bleed in.
vec3 grain(vec3 rgb, vec2 p, float pixel) {
    if (pixel >= 3.5 || GrassDetail.z < 1.0) return rgb;
    bool water = rgb.b > 1.18*rgb.r && rgb.b > rgb.g;
    bool grass = rgb.g > rgb.r*1.12 && rgb.g > rgb.b*1.2;
    vec4 sprite = grass ? GrassDetail : water ? WaterDetail :
        rgb.r > rgb.b*1.22 && rgb.g > rgb.b*1.17 ? SandDetail :
        rgb.b > .68 ? IceDetail : RockDetail;
    vec2 q = p/8.0;
    vec2 coord = fract(q+fract(floor(q.yx)*vec2(.4375,.3125)));
    ivec2 a = ivec2(sprite.xy+floor(coord*sprite.zw));
    ivec2 b = ivec2(sprite.xy+floor(fract(p/32.0)*sprite.zw));
    vec3 sampleA = texelFetch(SurfaceAtlas,a,0).rgb;
    if (pixel < .18) {
        ivec2 fine = ivec2(sprite.xy+floor(fract(p)*sprite.zw));
        sampleA = mix(sampleA,texelFetch(SurfaceAtlas,fine,0).rgb,.7*(1.0-smoothstep(.035,.18,pixel)));
    }
    vec3 contrast = sampleA-texelFetch(SurfaceAtlas,b,0).rgb;
    float detail = clamp(dot(contrast,vec3(.30,.55,.15)), -.24,.24);
    return rgb*(1.0+detail*(1.0-smoothstep(.8,3.5,pixel))*(water ? .35 : 1.0));
}


// PlanetSurveyTiles packs a 32x32 observed tile, 8x8 and 16x16 mips and one key row.
vec3 observation(ivec2 address) {
    vec4 sampleData = texelFetch(EarthSurvey, address, 0);
    return mix(albedo, sampleData.rgb, sampleData.a);
}

// Integer coordinates remain anchored to the source world during roll and translation.
vec3 measuredSurface(vec3 normal) {
    vec3 d=abs(normal);
    int axis = d.x >= d.y && d.x >= d.z ? 0 : (d.y >= d.z ? 1 : 2);
    int tag = int(EarthChart.y) + 2*axis + (normal[axis] < 0.0 ? 1 : 0);
    vec2 uv = axis == 0 ? surfacePoint.yz : (axis == 1 ? surfacePoint.xz : surfacePoint.xy);
    // Major axis of the world-space pixel footprint. Unlike fwidth's sum of
    // absolute derivatives, this length does not change just because we roll.
    vec3 dx = dFdx(surfacePoint), dy = dFdy(surfacePoint);
    float a = dot(dx,dx), b = dot(dx,dy), c = dot(dy,dy);
    float footprint = sqrt(0.5 * (a+c + length(vec2(a-c, 2.0*b))));
    if (footprint > 320.0) return albedo;
    ivec2 tile = ivec2(floor(uv / 512.0));
    ivec2 key = tile + ivec2(1027 * tag,0);
    ivec2 slot = (key & ivec2(15)) * ivec2(32, 75);
    ivec4 bytes = ivec4(texelFetch(EarthSurvey, slot + ivec2(0,42), 0) * 255.0 + 0.5);
    ivec2 stored = bytes.xz + bytes.yw * 256 - ivec2(32768);
    if (any(notEqual(key, stored))) {
        // Older saves still have absolute XZ samples around the north pole.
        if (axis != 1 || normal.y < 0.0) return albedo;
        slot = (tile & ivec2(15)) * ivec2(32,75);
        bytes = ivec4(texelFetch(EarthSurvey,slot + ivec2(0,42),0) * 255.0 + 0.5);
        if (any(notEqual(tile, bytes.xz + bytes.yw*256 - ivec2(32768)))) return albedo;
    }

    ivec2 cell = ivec2(floor(uv / 16.0)) - tile * 32;
    if (footprint <= 16.0) return observation(slot + cell);
    int mid = (cell.y / 2) * 16 + cell.x / 2;
    ivec2 middle = slot + ivec2(mid % 32, 34 + mid / 32);
    if (footprint < 32.0)
        return mix(observation(slot + cell), observation(middle), smoothstep(16.0, 32.0, footprint));
    int farCell = (cell.y / 4) * 8 + cell.x / 4;
    vec3 coarse = observation(slot + ivec2(farCell % 32, 32 + farCell / 32));
    if (footprint < 64.0)
        return mix(observation(middle), coarse, smoothstep(32.0, 64.0, footprint));
    return mix(coarse, albedo, smoothstep(96.0, 320.0, footprint));
}

void main() {
    vec3 n = normalize(radial);
    // Recover the slope from the actual projected triangle, in planet axes.
    // Atmosphere and the survey hemisphere still follow the radial direction.
    vec3 area = cross(dFdx(toEye), dFdy(toEye));
    float area2 = dot(area, area);
    vec3 slope = area2 > 1e-16 ? area * inversesqrt(area2) : n;
    if (dot(slope, n) < 0.0) slope = -slope;
    float cosine = dot(n, EarthSun);
    float day = smoothstep(-0.16, 0.22, cosine);
    float limb = pow(1.0 - clamp(dot(n, normalize(toEye)), 0.0, 1.0), 3.0);
    vec3 d = abs(n);
    vec2 uv = d.x >= d.y && d.x >= d.z ? surfacePoint.yz :
            (d.y >= d.z ? surfacePoint.xz : surfacePoint.xy);
    vec3 dx = dFdx(surfacePoint), dy = dFdy(surfacePoint);
    float pixel = sqrt(dot(dx,dx)+dot(dy,dy));
    vec3 surface = grain(measuredSurface(n),uv,pixel) * (0.12 + 0.88 * day * (0.5 + 0.5 * max(0.0, dot(slope, EarthSun))));
    vec3 air = vec3(0.22, 0.51, 0.93) * limb * (0.12 + 0.65 * day);
    fragColor = vec4(surface + air, 1.0) * ColorModulator;
}
