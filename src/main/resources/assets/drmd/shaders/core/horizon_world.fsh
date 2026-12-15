#version 150
in vec4 vertexColor;
in vec3 trueEyeVector;
in float sourceScale;
flat in int authoredOrbital;
uniform float InnerRadius;
uniform float FieldOuterRadius;
uniform vec3 EarthLimb;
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
void main() {
    // Recover the real slope before divergent coverage tests and radial compression.
    vec3 sourceEyeVector = trueEyeVector / max(sourceScale, 0.0000001);
    vec3 area = cross(dFdx(sourceEyeVector), dFdy(sourceEyeVector));
    vec3 normal = area * inversesqrt(max(dot(area,area),1e-15));
    if (normal.y < 0.0) normal = -normal;
    // Certified station/asteroid solids are opaque closed boxes. Ground and legacy
    // skirts retain their existing two-sided policy; native foreground depth stays authoritative.
    if (authoredOrbital == 1 && !gl_FrontFacing) discard;
    // Only clear texels in DH's own attachment have no owner. Do not
    // compare compressed MC depth with DH depth, or interpolate a silhouette.
    if (DhTarget.z >= 0.0) {
        ivec2 extent = textureSize(DhTerrainDepth, 0);
        ivec2 pixel = ivec2(gl_FragCoord.xy * vec2(extent) / DhTarget.xy);
        if (any(lessThanEqual(extent, ivec2(0)))) discard;
        float depth = texelFetch(DhTerrainDepth, clamp(pixel, ivec2(0), extent - 1), 0).r;
        if (depth != DhTarget.z) discard;
    }
    // Source weights use the original perspective, not the compressed per-vertex clip W.

    float horizontal = authoredOrbital == 1 ? length(sourceEyeVector) : length(sourceEyeVector.xz);

    float nearFade = 1.0 - smoothstep(FieldOuterRadius * 0.55, FieldOuterRadius, horizontal);
    vec4 colour = vertexColor * ColorModulator;
    colour.a *= nearFade;
    if (colour.a < 0.01) discard;
    if (authoredOrbital == 0) {
        vec3 sun = vec3(EarthLimb.y, EarthLimb.z, 0.0);
        float day = smoothstep(-.18,.36,sun.y);
        float slope = dot(normal,sun) - sun.y;
        float shade = clamp(1.0 + .53*slope - .18*(1.0-normal.y),.5,1.25);
        colour.rgb *= mix(vec3(.36,.42,.56),vec3(1),day) * shade;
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
    if (authoredOrbital == 0 && EarthLimb.x > 0.0 && sourceEyeVector.y < 0.0) {
        float facing = EarthLimb.z + 0.48 * EarthLimb.y * sourceEyeVector.x / max(horizontal, 1.0);
        float day = smoothstep(-0.38, 0.4, facing);
        float rim = 4.0 * nearFade * (1.0 - nearFade);
        float scattering = EarthLimb.x * rim * (0.35 + 0.65 * rim);
        vec3 air = mix(vec3(.08, .23, .54), vec3(.31, .67, 1.0), day);
        colour.rgb = mix(colour.rgb, air, 0.82 * scattering);
        colour.a += (ColorModulator.a - colour.a) * scattering * .48;
    }
    // Real scene geometry owns every depth except the sky background.
    gl_FragDepth = 0.999999;
    fragColor = colour;
}
