#version 150
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform vec2 SurfaceSize;
out vec4 fragColor;
void main() {
    vec2 uv = gl_FragCoord.xy / SurfaceSize;
    // The shaderpack may use a scaled world raster. Never interpolate across a foreground edge.
    ivec2 size = textureSize(Sampler1, 0);
    ivec2 pixel = clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
    if (gl_FragCoord.z > texelFetch(Sampler1, pixel, 0).r + 0.00000012) discard;
    fragColor = vec4(texture(Sampler0, uv).rgb, 1.0);
}
