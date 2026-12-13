#version 150
uniform sampler2D Sampler0;
uniform float Prism;
uniform vec2 SurfaceSize;
out vec4 fragColor;
void main() {
    vec2 uv = gl_FragCoord.xy / SurfaceSize;
    vec3 c=texture(Sampler0,uv).rgb;
    if (Prism>.5) {
        // Split only the reflected light. The aperture and depth stay at the real face.
        vec2 offset=vec2(1.75,.65)/SurfaceSize;
        c.r=texture(Sampler0,clamp(uv+offset,vec2(0.0),vec2(1.0))).r;
        c.b=texture(Sampler0,clamp(uv-offset,vec2(0.0),vec2(1.0))).b;
        c=c*vec3(.92,.70,1.0)+vec3(.12,.028,.15);
    }
    fragColor=vec4(c,1.0);
}
