#version 150
uniform sampler2D Depth;
uniform mat4 VP;
uniform mat4 InverseVP;
flat in vec4 source;
flat in vec4 target;
flat in vec3 colour;
out vec4 fragColor;

vec3 positionAt(vec2 uv,float depth) {
    vec4 p=InverseVP*vec4(vec3(uv,depth)*2.0-1.0,1.0);
    return p.xyz/p.w;
}

// Reject nearby depth discontinuities crossing the path to the emitter.
// No shadow map, terrain lookup or chunk rebuild is required.
float visibility(vec3 p,vec3 ray,float distanceToLight) {
    if (distanceToLight<1.05) return 1.0;
    for (int i=1;i<=3;i++) {
        vec3 q=p+ray*(float(i)*0.22);
        vec4 clip=VP*vec4(q,1.0);
        if (clip.w<=0.0) break;
        vec2 uv=clip.xy*(0.5/clip.w)+0.5;
        if (any(lessThan(uv,vec2(0.0))) || any(greaterThanEqual(uv,vec2(1.0)))) break;
        float z=textureLod(Depth,uv,0.0).r;
        if (z*2.0-1.0 < clip.z/clip.w) {
            float gap=length(q-positionAt(uv,z));
            if (gap>0.08 && gap<1.25) return 0.1;
        }
    }
    return 1.0;
}

void main() {
    vec2 uv=gl_FragCoord.xy/vec2(textureSize(Depth,0));
    float z=texelFetch(Depth,ivec2(gl_FragCoord.xy),0).r;
    vec3 p=positionAt(uv,z);
    vec3 n=cross(dFdx(p),dFdy(p));
    if (z>=1.0) discard;
    vec3 segment=target.xyz-source.xyz;
    float t=clamp(dot(p-source.xyz,segment)/max(dot(segment,segment),0.000001),0.0,1.0);
    vec3 ray=source.xyz+t*segment-p;
    float r2=dot(ray,ray);
    float falloff=1.0-r2/(source.w*source.w);
    if (falloff<=0.0) discard;
    float d=sqrt(r2);
    n*=inversesqrt(max(dot(n,n),1e-24));
    float cosine=dot(n,ray)/max(d,0.001);
    // A luminous block's own surface surrounds its centre.
    float diffuse=mix(1.0,max(0.0,cosine),smoothstep(0.45,0.95,d));
    if (diffuse<=0.001) discard;
    float energy=target.w*falloff*falloff*diffuse*visibility(p,ray,d)/(1.0+0.12*r2);
    fragColor=vec4(min(colour*energy,vec3(0.92)),0.0);
}
