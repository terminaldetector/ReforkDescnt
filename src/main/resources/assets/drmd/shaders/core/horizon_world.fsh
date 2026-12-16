#version 150
in vec4 vertexColor;
in vec3 trueEyeVector;
in float sourceScale;
flat in int authoredOrbital;
flat in int terrain;
uniform sampler2D HorizonDepth;
uniform int SurfacePass;
uniform float SurfaceArrival;
uniform float DhGapOpacity;
uniform vec4 DhProjection;
uniform vec3 DhRange;
uniform float InnerRadius;
uniform float FieldOuterRadius;
uniform vec3 EarthLimb;
// Local eye relative to Earth centre, signed dominant world axis (or 0 for columns).
uniform vec4 ChartEye;
uniform vec4 WeatherAir;
uniform sampler2D DhTerrainDepth;
uniform vec3 DhTarget;
uniform vec4 ColorModulator;
uniform vec4 FogColor;
uniform float Ps1FarFogDensity;
uniform float Ps1SkyFogMix;
uniform vec3 Ps1SkyFogColor;
uniform float Ps1FogStart;
uniform float Ps1FogEnd;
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

// Search the real, often incomplete, DH frontier. Clamp to the attachment so
// moving a ridge to the viewport edge never turns it into a coverage boundary.
bool gap(ivec2 p, ivec2 last, int stride) {
    ivec2 d = ivec2(stride, 0);
    return texelFetch(DhTerrainDepth, min(last,p+d), 0).r == DhTarget.z
        || texelFetch(DhTerrainDepth, max(ivec2(0),p-d), 0).r == DhTarget.z
        || texelFetch(DhTerrainDepth, min(last,p+d.yx), 0).r == DhTarget.z
        || texelFetch(DhTerrainDepth, max(ivec2(0),p-d.yx), 0).r == DhTarget.z;
}

float boundary(ivec2 p, ivec2 size, float forward) {
    // Where only the generator is known, terrain colours can disagree with
    // saved cubes. Allow a broader handoff there than at measured cuts.
    float width = terrain == 2 ? 192.0 : 48.0;
    float pixels = clamp(.5 * width * float(size.y) / max(forward * abs(DhProjection.w), .001),
                         2.0, terrain == 2 ? 96.0 : 32.0);
    int radius = int(ceil(pixels));
    ivec2 last = size - 1;
    int lo = 0, hi = radius;
    if (!gap(p,last,radius)) {
        // Also catch a single exposed texel inside a sparse tile.
        if (!gap(p,last,1)) return 0.0;
        hi = 1;
    }
    for (int i=0; i<7 && hi-lo>1; ++i) {
        int mid = (lo+hi)/2;
        if (gap(p,last,mid)) hi=mid;
        else lo=mid;
    }
    return 1.0 - smoothstep(0.0, pixels, float(hi)-.5);
}

float surveyWeight(vec3 eye, float distance, out bool clearPixel) {
    clearPixel = false;
    if (DhTarget.z < 0.0) return 1.0;
    ivec2 size = textureSize(DhTerrainDepth, 0);
    if (any(lessThanEqual(size, ivec2(0)))) return 0.0;
    vec2 uv = gl_FragCoord.xy / DhTarget.xy;
    ivec2 p = clamp(ivec2(uv * vec2(size)), ivec2(0), size-1);
    float depth = texelFetch(DhTerrainDepth, p, 0).r;
    if (depth == DhTarget.z) {
        clearPixel = true;
        return 1.0;
    }
    if (ColorModulator.a <= 0.0) return 0.0;
    // Only compare depth-matched surfaces. Keep DH buildings, silhouettes and
    // unknown matrices intact, including when the native projection is compressed.
    if (terrain == 0 || DhProjection.y == 0.0 || eye.y >= 0.0) return 0.0;
    float forward = DhProjection.y / (DhProjection.x + (depth - 1.0) * DhRange.z + 1.0);
    if (!(forward > 0.0) || isinf(forward)) return 0.0;
    vec2 offset = (2.0*uv - 1.0) * DhProjection.zw;
    float ray = forward * sqrt(1.0 + dot(offset,offset));
    float down = -eye.y / max(distance,.001);
    float tolerance = clamp(2.0 + .006 * ray, 3.0, 20.0);
    float delta = abs(ray - distance) * max(.30, down);
    float confidence = (1.0 - smoothstep(.35*tolerance,tolerance,delta))
            * smoothstep(.025,.15,down) * smoothstep(96.0,192.0,ray);
    if (confidence <= 0.0) return 0.0;
    // Distances on the two axes are independent. Do not advance the vertical
    // handoff just because the pilot is looking towards the edge of the map.
    // DH's horizontal/vertical extents are always Minecraft XZ/Y, even on the side faces.
    vec3 world = abs(ChartEye.w)==1.0 ? eye.yxz : (abs(ChartEye.w)==3.0 ? eye.xzy : eye);
    float radial = DhRange.x > 0.0 ? length(world.xz) / DhRange.x : 0.0;
    float vertical = DhRange.y > 0.0 ? (ChartEye.w==0.0 ? -world.y : abs(world.y)) / DhRange.y : 0.0;
    float progress = smoothstep(.66,.96,max(radial, vertical));
    if (progress < 1.0) progress = mix(progress,1.0,boundary(p,size,forward));
    return confidence * progress;
}

void main() {
    // Recover the real slope before divergent coverage tests and radial compression.
    vec3 sourceEyeVector = trueEyeVector / max(sourceScale, 0.0000001);
    float range = length(sourceEyeVector);
    // Linear source distance in a private D32F target. The same vertices and
    // interpolation are used in both passes, independent of page draw order.
    const float depthSpan = 1048576.0;
    if (SurfacePass == 1) {
        gl_FragDepth = range / depthSpan;
        fragColor = vec4(0.0);
        return;
    }
    vec3 dx = dFdx(sourceEyeVector), dy = dFdy(sourceEyeVector);
    vec3 area = cross(dx,dy);
    float pixel = sqrt(dot(dx,dx)+dot(dy,dy));
    vec3 normal = area * inversesqrt(max(dot(area,area),1e-15));
    if (normal.y < 0.0) normal = -normal;
    if (authoredOrbital == 1 && !gl_FrontFacing) discard;
    if (SurfacePass == 2) {
        float front = texelFetch(HorizonDepth,ivec2(gl_FragCoord.xy),0).r;
        if (front < 1.0 && range - front * depthSpan > max(.002,range*.000001)) discard;
    }
    bool clearPixel;
    float share = surveyWeight(sourceEyeVector, range, clearPixel);
    if (share <= 0.0) discard;

    float horizontal = authoredOrbital == 1 ? length(sourceEyeVector) : length(sourceEyeVector.xz);

    float nearFade = 1.0 - smoothstep(FieldOuterRadius * 0.55, FieldOuterRadius, horizontal);
    vec4 colour = (vertexColor / max(sourceScale, 0.0000001)) * ColorModulator;
    if (clearPixel && terrain != 0 && sourceEyeVector.y < 0.0 && DhGapOpacity > 0.0) {
        float start = max(24.0, InnerRadius * .5);
        // A clear DH depth sample and a surviving native depth test already
        // prove there is no foreground. A second near hole leaves sky below
        // the pilot on a fresh cubic column. Keep the altitude guard.
        float fill = (ChartEye.w != 0.0 ? 1.0 : smoothstep(start, start + 16.0, horizontal)) * DhGapOpacity;
        colour.a = max(colour.a, vertexColor.a / max(sourceScale, 0.0000001) * fill);
    }
    colour.a *= nearFade;
    if (colour.a < 0.01) discard;
    vec3 sun = vec3(EarthLimb.y, EarthLimb.z, 0.0);
    vec3 up = vec3(0.0,1.0,0.0);
    if (ChartEye.w != 0.0) {
        // Re-express Cubism's world sun in the same axes as the observed slopes.
        if (abs(ChartEye.w)==1.0) sun=sun.yxz;
        if (abs(ChartEye.w)==3.0) sun=sun.xzy;
        sun.y*=sign(ChartEye.w);
        up=normalize(ChartEye.xyz+sourceEyeVector);
    }
    float incident=dot(sun,up);
    if (authoredOrbital == 0) {
        if (ChartEye.w != 0.0) {
            if (terrain != 0) colour.rgb=grain(colour.rgb,ChartEye.xz+sourceEyeVector.xz,pixel);
            float day = smoothstep(-.16,.22,incident);
            colour.rgb *= .12 + .88*day*(.5+.5*max(0.0,dot(normal,sun)));
        } else {
            float day = smoothstep(-.18,.36,sun.y);
            float slope = dot(normal,sun) - sun.y;
            float shade = clamp(1.0 + .53*slope - .18*(1.0-normal.y),.5,1.25);
            colour.rgb *= mix(vec3(.36,.42,.56),vec3(1),day) * shade;
        }
        float air = max(length(sourceEyeVector)-64.0,0.0);
        colour.rgb = mix(colour.rgb,WeatherAir.rgb,.79*(1.0-exp(-WeatherAir.a*air/720.0)));
    }
    // Style uses uncompressed source distance; alpha and geometry/depth ownership stay original.
    if (Ps1FarFogDensity > 0.0) {
        float distance = length(sourceEyeVector);
        float amount = smoothstep(Ps1FogStart, Ps1FogEnd, distance) * FogColor.a;
        vec3 haze = mix(FogColor.rgb, Ps1SkyFogColor, Ps1SkyFogMix);
        colour.rgb = mix(colour.rgb, haze, amount);
    }
    // Only actual ground fragments get atmospheric scattering. No full-screen
    // fog, no lunar outline and no tint on orbital stations or asteroids.
    if (authoredOrbital == 0 && EarthLimb.x > 0.0 && dot(sourceEyeVector,up) < 0.0) {
        float facing = ChartEye.w != 0.0 ? incident :
                EarthLimb.z + 0.48 * EarthLimb.y * sourceEyeVector.x / max(horizontal, 1.0);
        float day = smoothstep(-0.38, 0.4, facing);
        // A view down onto the ice is not a grazing ray. Use the same cubic
        // grazing-angle law as the outer Cubism shell, independent of mesh LOD.
        float grazing = 1.0 - clamp(-dot(sourceEyeVector,up) / max(range,.001),0.0,1.0);
        float scattering = EarthLimb.x * grazing * grazing * grazing;
        vec3 air = mix(vec3(.08, .23, .54), vec3(.31, .67, 1.0), day);
        colour.rgb = mix(colour.rgb, air, 0.82 * scattering);
    }
    colour.a *= share * (terrain != 0 ? SurfaceArrival : 1.0);
    // Real scene geometry owns every depth except the sky background.
    gl_FragDepth = 0.999999;
    fragColor = colour;
}
