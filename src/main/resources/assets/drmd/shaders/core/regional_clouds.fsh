#version 150
uniform sampler2D DhTerrainDepth;
uniform vec3 DhTarget;
uniform vec4 City;
in vec2 front;
in vec4 light;
in vec3 district;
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

void main() {
    float footprint = length(fwidth(front));
    // Composited DH has its own depth range and may use reversed Z.
    if (DhTarget.z >= 0.0) {
        ivec2 size = textureSize(DhTerrainDepth, 0);
        if (any(lessThanEqual(size, ivec2(0)))) discard;
        ivec2 pixel = clamp(ivec2(gl_FragCoord.xy * vec2(size) / DhTarget.xy), ivec2(0), size - 1);
        if (texelFetch(DhTerrainDepth, pixel, 0).r != DhTarget.z) discard;
    }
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

    // Cold avenue lighting, warm industrial district to the west. A radial falloff
    // leaves clear night sky outside the city. The same light reaches passing clouds.
    vec2 p = district.xz / 160.0;
    vec2 warm = p + vec2(.64, -.24);
    vec2 cool = p - vec2(.46, -.18);
    vec3 reflected = vec3(0.0);
    if (City.w > 0.0) reflected = City.w * (vec3(1.0,.39,.17) * exp(-dot(warm,warm)*.87)
                            + vec3(.12,.64,.97) * exp(-dot(cool,cool)*.68));
    if (front.x < -32.0) {
        float power = max(reflected.x,max(reflected.y,reflected.z));
        fragColor = vec4(reflected / max(power,.001), light.a * power);
        return;
    }

    float grain = .5;
    if (footprint < .6) grain = .62 * cloud(front) + .26 * cloud(front*2.23+18.0) + .12 * cloud(front*5.9);
    grain = mix(grain,.5,smoothstep(.09,.6,footprint));
    float puff = smoothstep(.23, .72, grain);
    float alpha = light.a * mix(.45, 1.0, puff);
    vec3 daylight = mix(vec3(.48,.56,.71),vec3(.98,.985,1.0),puff);
    vec3 lit = daylight*light.r + vec3(.61,.74,1.0)*light.b;
    lit += reflected * (.16 + .65 * light.g);
    fragColor = vec4(lit,alpha);
}
