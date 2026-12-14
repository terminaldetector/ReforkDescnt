#version 150
uniform mat4 VP;
uniform vec4 A[24];
uniform vec4 B[24];
uniform vec4 Tint[24];
flat out vec4 source;
flat out vec4 target;
flat out vec3 colour;

// Clip-space bounds for a swept sphere. A near-plane crossing must
// cover both camera sides instead of projecting a negative w.
void main() {
    source=A[gl_InstanceID];
    target=B[gl_InstanceID];
    colour=Tint[gl_InstanceID].rgb;
    vec4 a=VP*vec4(source.xyz,1.0), b=VP*vec4(target.xyz,1.0);
    mat4 rows=transpose(VP);
    vec3 r=source.w*vec3(length(rows[0].xyz),length(rows[1].xyz),length(rows[3].xyz));
    vec3 lo=min(a.xyw,b.xyw)-r, hi=max(a.xyw,b.xyw)+r;
    vec2 v=vec2(gl_VertexID & 1, (gl_VertexID >> 1) & 1);
    vec2 lower=vec2(-1.0), upper=vec2(1.0);
    if (lo.z>0.001) {
        lower=max(lower,min(lo.xy/lo.z,lo.xy/hi.z));
        upper=min(upper,max(hi.xy/lo.z,hi.xy/hi.z));
    }
    if (hi.z<=0.0 || any(greaterThan(lower,upper))) lower=upper=vec2(2.0);
    gl_Position=vec4(mix(lower,upper,v),0.0,1.0);
}
