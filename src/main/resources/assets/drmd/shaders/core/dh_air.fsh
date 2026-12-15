#version 150
uniform sampler2D DhTerrainDepth;
uniform vec4 Target;
uniform vec4 Projection;
uniform vec4 Air;
out vec4 fragColor;
void main() {
    ivec2 size = textureSize(DhTerrainDepth, 0);
    if (any(lessThanEqual(size, ivec2(0)))) discard;
    vec2 uv = gl_FragCoord.xy / Target.xy;
    ivec2 p = clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
    float depth = texelFetch(DhTerrainDepth,p,0).r;
    if (depth == Target.z) discard;
    float z = Projection.y / (Projection.x + (depth - 1.0) * Target.w + 1.0);
    if (!(z > 0.0)) discard;
    vec2 offset = (2.0 * uv - 1.0) * Projection.zw;
    float lengthInAir = max(z * sqrt(1.0 + dot(offset,offset)) - 64.0,0.0);
    float extinction = 1.0 - exp(-Air.w * lengthInAir / 720.0);
    fragColor = vec4(Air.rgb, .79 * extinction);
}
