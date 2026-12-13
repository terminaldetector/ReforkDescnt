#version 150
uniform sampler2D Sampler0;
uniform float Prism;
uniform vec4 Dynamics; // loop angle, personal progress, mirror proximity, motion
uniform vec3 Scene;
in vec3 ray;
out vec4 fragColor;

const float TAU = 6.283185307;
mat2 turn(float a) { float c=cos(a), s=sin(a); return mat2(c,s,-s,c); }
float stroke(float u, float width) {
    float w=max(fwidth(u),0.0001);
    return (1.0-smoothstep(width,width+w,abs(fract(u+.5)-.5))) * (1.0-smoothstep(.16,.52,w));
}
void main() {
    if (Scene.z>.5) {
        ivec2 size=textureSize(Sampler0,0);
        ivec2 p=clamp(ivec2(gl_FragCoord.xy/Scene.xy*vec2(size)),ivec2(0),size-1);
        if (gl_FragCoord.z>texelFetch(Sampler0,p,0).r+0.00000012) discard;
    }
    float t=Dynamics.x, stage=Dynamics.y, mirror=Dynamics.z;
    float chroma=smoothstep(.06,.81,stage);
    float mesh=smoothstep(.36,1.0,stage);
    vec3 n=normalize(ray);
    // Bearings are in world space, including roll. Displaced bands drift along latitude.
    float band=floor((n.y+1.0)*47.0);
    float signal=sin(band*73.392+29.0*t)*sin(53.0*t+band*.77);
    float tear=smoothstep(.66,.96,signal)*Dynamics.w*chroma;
    n.xz=turn(.1*tear+.036*sin(13.0*t+n.y*8.0))*n.xz;
    n.yz=turn(.12*sin(7.0*t)+.065*sin(n.x*5.0+11.0*t))*n.yz;
    // Six pairs of opposing sectors open out near the mirror alcove.
    vec2 p=n.xy;
    float r=length(p);
    float a=atan(p.y,p.x+0.000001);
    float folded=abs(mod(a+TAU/24.0,TAU/12.0)-TAU/24.0);
    vec2 facet=r*vec2(cos(folded),sin(folded));
    p=mix(p,facet,mirror);
    float thread=mix(a,folded,mirror);
    float swell=sin(7.0*p.y+2.4*sin(3.0*p.x+13.0*t)+17.0*t);
    float pool=cos(9.0*p.x-2.0*p.y+1.4*swell-19.0*t);
    float relief=2.2*pool+1.4*swell+1.7*sin(7.0*n.z+2.0*pool+11.0*t);
    float ring=-log(max(.018,r+.012))+.072*relief;
    float twist=thread+ring*.35+.21*sin(6.0*r+17.0*t);
    float tide=ring*4.8+.6*sin(6.0*twist+13.0*t)+12.0*t/TAU;
    // White enamel at entry, then broad, stepped ribbons of colour.
    vec3 porcelain=mix(vec3(.79,.88,.96),vec3(1.0,.993,.955),.5+.5*cos(tide*2.5+relief));
    porcelain+=vec3(.028,-.018,.018)*pool;
    porcelain-=vec3(.17,.11,.055)*stroke(tide,.009);
    float stripe=.5+.5*sin(tide*2.8+relief*.45+17.0*t);
    float ink=smoothstep(.17,.19,stripe)*.28+smoothstep(.42,.46,stripe)*.38+smoothstep(.76,.79,stripe)*.34;
    vec3 pigment=.54+.44*cos(vec3(.1,2.05,4.3)+relief*.43+ink*3.7+7.0*t);
    vec3 colour=mix(porcelain,pigment*(.36+.58*ink),chroma);
    // A triangular tunnel with a thin secondary filament and a fixed dark interstice.
    float radial=twist*(24.0/TAU)+.42*pool+5.0*t/TAU;
    float depth=ring*7.0+13.0*t/TAU;
    float lines=max(stroke(radial,.018),stroke(depth,.021));
    float braces=stroke(radial+depth,.009);
    float contour=stroke(tide*2.0,.016);
    vec3 neon=mix(vec3(.05,.96,1.0),vec3(1.0,.19,.73),.5+.5*sin(5.0*twist+depth*.61-11.0*t));
    vec3 night=vec3(.026,.016,.096)+.24*pigment*ink;
    float focus=smoothstep(.02,.12,r);
    night+=neon*(.82*lines+.36*braces)*focus + vec3(.69,.5,.98)*.56*contour;
    colour=mix(colour,night,mesh);
    colour+=mirror*vec3(.22,.16,.1)*stroke(folded*24.0/TAU,.009);
    colour=mix(colour,colour.brg,.38*tear);
    if (Prism>.5) colour=colour*vec3(.92,.70,1.0)+vec3(.12,.028,.15);
    fragColor=vec4(clamp(colour,0.0,1.0),1.0);
}
