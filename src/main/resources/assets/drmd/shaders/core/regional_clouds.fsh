#version 150
uniform sampler2D DhTerrainDepth;
uniform vec3 DhTarget;
uniform vec3 CloudDepth;
uniform mat4 ProjMat;
uniform vec4 City;
uniform vec4 Coast;
flat in vec2 landmarkZ;
in vec2 front;
in vec4 light;
in vec3 district;
uniform vec3 EyeOffset;
uniform vec3 PlanetAnchor;
flat in vec3 origin;
flat in vec3 extent;
in vec3 segment;
out vec4 fragColor;

// Interpolate value noise in the moving front's own basis. No screen or camera seed.
float hash(vec2 p) {
    vec3 q = fract(p.xyx * vec3(.1031, .1173, .1217));
    q += dot(q, q.yzx + 31.79);
    return fract((q.x + q.y) * q.z);
}
float cloud(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f*f*(3.0 - 2.0*f);
    return mix(mix(hash(i), hash(i+vec2(1,0)), f.x),
               mix(hash(i+vec2(0,1)), hash(i+vec2(1,1)), f.x), f.y);
}

// Interpolated noise slices in the travelling cloud frame. Each sample
// changes in all three axes and stays fixed under camera roll.
float vapour(vec3 p) {
    float z = floor(p.z);
    vec2 uv = p.xy + vec2(17.,37.) * z;
    float f = p.z - z;
    return mix(cloud(uv),cloud(uv + vec2(17.,37.)), f*f*(3.-2.*f));
}

vec3 reflectedCity(vec2 xz) {
    if (City.w <= 0.) return vec3(0.);
    vec2 p = xz / 160.;
    vec2 warm = p + vec2(.64, -.24);
    vec2 cool = p - vec2(.46, -.18);
    return City.w * (vec3(1.,.39,.17) * exp(-dot(warm,warm)*.87)
                  + vec3(.12,.64,.97) * exp(-dot(cool,cool)*.68));
}

// Native blocks use the game's projection, not the DH near/far pair.
// The vertex shader retains the original clip W past the native far plane.
bool crosses(vec3 eye, vec3 ray, float radius) {
    float along = max(0., -dot(eye,ray));
    vec3 gap = eye + ray*along;
    return dot(gap,gap) < radius*radius;
}

float nativeDepth(float forward) {
    if (ProjMat[2][3] != -1. || ProjMat[3][2] >= 0.) return 1.;
    float ndc = ProjMat[3][2] / max(.05,forward) - ProjMat[2][2];
    // The late city and coastal meshes reserve depth bins beyond the native
    // view range for self-occlusion. Match meridian.vsh and cubism_station.vsh
    // on rays hitting those bounds. DH itself always uses real distances.
    if (Coast.w >= 0. && ProjMat[2][2] < -1.) {
        float farPlane = ProjMat[3][2] / (ProjMat[2][2] + 1.);
        float start = .375*farPlane;
        if (forward > start) {
            vec3 eye = City.xyz + EyeOffset;
            vec3 direction = normalize(district - eye);
            bool city = crosses(eye,direction,256.);
            bool dish = Coast.w > 0. && crosses(Coast.xyz+EyeOffset,direction,190.);
            if (city || dish) {
                bool firstCity = city && (!dish || landmarkZ.x <= landmarkZ.y);
                float centre = firstCity ? landmarkZ.x : landmarkZ.y;
                float radius = firstCity ? 256. : 190.;
                float t = clamp((forward-max(start,centre-radius))/(2.*radius),0.,1.);
                float band = -ProjMat[3][2]*(1./start-1./farPlane);
                ndc = 1. - band*(1.-t);
                if (!firstCity && t<1.) ndc -= .00000024;
            }
        }
    }
    return clamp(1. + (ndc - 1.) / CloudDepth.z, 0., 1.);
}

void main() {
    float footprint = length(fwidth(front));
    if (front.x > 0. && gl_FrontFacing) discard;
    float limit = 1.;
    // Composited DH has its own depth range and may use reversed Z.
    if (DhTarget.z >= 0.0) {
        ivec2 size = textureSize(DhTerrainDepth, 0);
        if (any(lessThanEqual(size, ivec2(0)))) discard;
        ivec2 pixel = clamp(ivec2(gl_FragCoord.xy * vec2(size) / DhTarget.xy), ivec2(0), size - 1);
        float z = texelFetch(DhTerrainDepth, pixel, 0).r;
        if (z != DhTarget.z) {
            if (CloudDepth.y == 0.) discard;
            float obstacle = CloudDepth.y / (CloudDepth.x + (z - 1.) * CloudDepth.z + 1.);
            if (!(obstacle > 0.)) discard;
            // Clip the interval to terrain, including a ridge *inside* a cloud.
            limit = min(1.,obstacle * gl_FragCoord.w);
            if (front.x < 0. && limit < 1.) discard;
        }
    }
    gl_FragDepth = nativeDepth(1. / gl_FragCoord.w);
    // Fair-weather cirrus and molecular haze share one cap, with a filtered
    // transition from high-frequency wind streaks to orbital-scale cloud bands.
    if (front.x < -1024.0) {
        vec2 uv = front + vec2(4096.0,0.0);
        float fine = 0.5;
        if (footprint < .65) {
            fine = .67 * cloud(uv) + .33 * cloud(vec2(uv.x*.8+uv.y*.45, uv.y*3.4));
            fine = mix(fine,.5,smoothstep(.12,.65,footprint));
        }
        float cover = smoothstep(.31,.79,light.b*.65+fine*.53) * min(1.0,light.b*5.0);
        vec3 dusk = vec3(.54,.18,.04) * light.g;
        vec3 air = mix(vec3(.05,.085,.17),vec3(.46,.72,.97),light.r) + dusk;
        vec3 ice = mix(vec3(.11,.16,.26),vec3(.99,.995,1.0),light.r) + dusk;
        float alpha = light.a + cover*.52;
        fragColor = vec4(mix(air,ice,cover*.52/max(alpha,.001)),alpha);
        return;
    }
    if (front.x < -64.0) { fragColor = light; return; } // distant lightning or rain shaft

    if (front.x < -32.0) {
        vec3 reflected = reflectedCity(district.xz);
        float power = max(reflected.x,max(reflected.y,reflected.z));
        fragColor = vec4(reflected / max(power,.001), light.a * power);
        return;
    }

    // Only the back of the box emits. Intersect the view ray with the unit
    // sphere in scaled local space. Closest approach avoids cancellation
    // between squared distances in the orbital view.
    float toExit = length(segment);
    vec3 ray = segment / max(toExit, .00001);
    float t = -dot(origin,ray);
    vec3 closest = origin + t * ray;
    float halfChord = sqrt(max(0.,1. - dot(closest,closest)));
    float start = max(-t,-halfChord);
    float path = min(halfChord, limit * toExit - t) - start;
    if (path <= .00001) discard;
    // A short inset prevents a cockpit model being covered when inside fog.
    gl_FragDepth = nativeDepth((t + start + min(.2*path, 4./length(ray*extent))) / (toExit * gl_FragCoord.w));
    float mid = start + .5 * path;
    vec3 samplePoint = closest + mid*ray;
    vec3 local = samplePoint * extent;
    vec3 coords = local / vec3(225.,166.,88.) + front.x;
    // Use two additional density samples only for broad paths close by.
    float distanceToFront = max(0., t + start) * length(ray * extent);
    float detail = 1. - smoothstep(3600.,12500.,distanceToFront);
    float grain = vapour(coords);
    if (detail > 0.) {
        vec3 offset = ray * extent * min(path*.26, 100./length(ray * extent));
        float nearGrain = vapour(coords * 2.21 - offset/126.);
        float farGrain = vapour(coords * 4.83 + offset/97.);
        grain = mix(grain, .55*grain+.29*nearGrain+.16*farGrain, detail);
    }
    grain = mix(grain,.5,smoothstep(11200.,27000.,distanceToFront));
    float billow = smoothstep(.21,.8,grain);
    float edge = smoothstep(.01, .92, halfChord + .43 * (grain-.5));
    float thickness = path * (.36 + .91*billow) * edge;
    float alpha = 1. - exp(-light.a * thickness * 1.12);
    float top = clamp(.5+.5*(closest.z + ray.z*start), 0., 1.);
    vec3 lit = mix(vec3(.43,.51,.65),vec3(1.,.995,.96),.47*top+.53*billow)*light.r;
    lit += vec3(.61,.74,1.)*light.b;
    if (City.w > 0.) {
        vec2 eye = City.xz + EyeOffset.xz;
        vec2 pos = mix(eye,district.xz,clamp((t+start+.14*path)/toExit,0.,1.));
        lit += reflectedCity(pos)*(.81-.64*top);
    }
    // Blend remote, grazing banks into scattered skylight before small lobes
    // become sub-pixel. Leave the cloud layer intact for downward orbital views.
    vec3 view = district - (City.xyz + EyeOffset);
    float grazing = 1. - smoothstep(.015, .24, abs(dot(normalize(view),normalize(PlanetAnchor + EyeOffset))));
    float mist = grazing*smoothstep(2200.,13800.,distanceToFront);
    vec3 air = mix(vec3(.055,.09,.16),vec3(.69,.79,.9),light.r);
    fragColor = vec4(mix(lit,air,mist*.65),alpha*(1.-mist*.55));
}
