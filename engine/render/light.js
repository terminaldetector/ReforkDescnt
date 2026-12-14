export const fragment = `#version 300 es
precision highp float;
precision highp int;
precision highp usampler3D;
precision highp usampler2D;
out vec4 frag;
uniform usampler3D pool;
uniform usampler2D pages;
uniform vec4 tint[24];
uniform vec4 origin[40], low[40], high[40];
uniform mat3 local[40], view;
uniform int count;
uniform vec3 sun, zenith, skyColor;
uniform float air, time;
uniform vec3 lens;

float hash(vec3 p){
 p=fract(p*.1031);p+=dot(p,p.yzx+33.33);return fract((p.x+p.y)*p.z);
}
int brick(int id,ivec3 cell){
 ivec3 a=(cell>>4)+8;
 if(any(lessThan(a,ivec3(0)))||any(greaterThan(a,ivec3(15))))return -1;
 return int(texelFetch(pages,ivec2(a.x+a.y*16,a.z+id*16),0).r)-1;
}
int sampleCell(int k,ivec3 c){
 ivec3 base=ivec3(k&15,(k>>4)&15,k>>8)*16;
 return int(texelFetch(pool,base+(c&15),0).r);
}
float occ(int i,ivec3 c){
 int k=brick(i,c);
 return k<0?0.:float(sampleCell(k,c)>0);
}
struct Hit{float t;int i;int m;vec3 n;ivec3 c;vec3 uv;};
vec3 axisMin(vec3 d){
 return d.x<=min(d.y,d.z)?vec3(1,0,0):d.y<=d.z?vec3(0,1,0):vec3(0,0,1);
}
Hit trace(vec3 eye,vec3 rd,float limit,bool shadow){
 Hit best=Hit(limit,-1,0,vec3(0),ivec3(0),vec3(0));
 for(int i=0;i<40;i++){
  if(i>=count)break;
  vec3 o=local[i]*(eye-origin[i].xyz)*origin[i].w;
  vec3 d=local[i]*rd;
  d=mix(d,vec3(.0000001),lessThan(abs(d),vec3(.0000001)));
  vec3 r=1./d;
  vec3 a=(low[i].xyz-o)*r,b=(high[i].xyz-o)*r;
  vec3 mn=min(a,b),mx=max(a,b);
  float nearT=max(0.,max(max(mn.x,mn.y),mn.z));
  float farT=min(best.t*origin[i].w,min(min(mx.x,mx.y),mx.z));
  if(farT<=nearT)continue;
  vec3 signD=sign(d),positive=max(signD,0.);
  vec3 side=axisMin(-mn);
  // Two-level DDA, t in local cells. Never march by a guessed distance.
  for(int j=0;j<52;j++){
   if(nearT>=farT)break;
   ivec3 c=ivec3(floor(o+d*(nearT+.0006)));
   ivec3 ch=c>>4;
   vec3 exitT=(vec3(ch)*16.+positive*16.-o)*r;
   float end=min(farT,min(exitT.x,min(exitT.y,exitT.z)));
   int k=brick(i,c);
   if(k>=0){
    vec3 steps=(vec3(c)+positive-o)*r;
    for(int h=0;h<49;h++){
     if(nearT>=end||any(notEqual(c>>4,ch)))break;
     int m=sampleCell(k,c);
     if(m>0){
      best=Hit(nearT/origin[i].w,i,m,-signD*side,c,clamp(o+nearT*d-vec3(c),0.,1.));
      if(shadow)return best;
      farT=-1.;break;
     }
     side=axisMin(steps);
     nearT=dot(steps,side);
     c+=ivec3(side*signD);
     steps+=abs(r)*side;
    }
   }
   side=axisMin(exitT);
   nearT=end;
  }
 }
 return best;
}
float stars(vec3 d,float k){
 vec3 p=d*k;
 float f=hash(floor(p));
 return smoothstep(.975,1.,f)*smoothstep(.3,0.,length(fract(p)-.5));
}
vec3 sky(vec3 d){
 float u=dot(d,zenith);
 vec3 space=mix(vec3(.019,.029,.081),vec3(.10,.165,.29),.5+.5*d.y);
 float band=dot(d,normalize(vec3(-.44,1.,.04)))+.045*sin(d.x*14.+d.z*3.);
 space+=vec3(.13,.09,.19)*exp(-9.*abs(band))*(.8+.2*sin(d.x*33.+d.z*8.));
 space+=vec3(.93,.94,1.)*(stars(d,94.)+stars(d,192.)*.7+stars(d,57.)*.8);
 float h=exp(-max(0.,u)*3.2);
 vec3 haze=mix(vec3(.04,.23,.44),skyColor,h);
 float g=max(dot(d,sun),0.);
 return mix(space,haze,air*(.34+.66*h))+vec3(1.,.7,.4)*(pow(g,18.)*.42+pow(g,240.)*.74+smoothstep(.99945,.99955,g)*2.);
}
void main(){
 vec2 uv=(gl_FragCoord.xy-.5*lens.xy)/lens.y;
 vec3 rd=view*normalize(vec3(uv*lens.z,-1));
 Hit hit=trace(vec3(0),rd,5000.,false);
 vec3 col;
 if(hit.i<0)col=sky(rd);
 else{
  int i=hit.i;
  vec3 n=transpose(local[i])*hit.n;
  vec3 pt=rd*hit.t;
  vec4 mat=tint[hit.m];
  float l=max(dot(n,sun),0.);
  if(l>0.&&mat.a==0.&&trace(pt+n*(.002/origin[i].w),sun,120.,true).i>=0)l=0.;
  float ao=1.;
  vec3 cell=vec3(hit.c);
  if(hit.t*origin[i].w<100.){
   ivec3 f=hit.c+ivec3(hit.n);
   vec3 w=hit.uv-.5;
   vec3 s=sign(w)*(1.-abs(hit.n));
   vec3 a=abs(w)*2.;a*=a;
   if(s.x!=0.)ao-=.20*a.x*occ(i,f+ivec3(s.x,0,0));
   if(s.y!=0.)ao-=.20*a.y*occ(i,f+ivec3(0,s.y,0));
   if(s.z!=0.)ao-=.20*a.z*occ(i,f+ivec3(0,0,s.z));
  }
  float grain=hash(cell+80.)-.5;
  float bounce=dot(n,zenith);
  vec3 ambient=vec3(.43,.48,.64)+vec3(.10,.14,.16)*bounce+max(0.,-bounce)*vec3(.26,.11,.07);
  vec3 lamp=vec3(.56,.64,.68)*max(0.,dot(-rd,n))/(1.+.037*hit.t*hit.t);
  vec3 light=ambient+vec3(.72,.60,.42)*l+lamp;
  col=mat.rgb*light*ao*(1.+grain*.16);
  col+=vec3(.04,.035,.065)*(1.-l);
  if(mat.a>0.)col=mat.rgb*1.14+vec3(.04);
  if(low[i].w>0.)col+=vec3(1.,.19,.1)*low[i].w;
  float mist=(1.-exp(-.009*hit.t))*air;
  col=mix(col,skyColor,mist*.67*exp(-max(dot(rd,zenith),0.)*4.));
  col+=vec3(.14,.22,.33)*(1.-exp(-hit.t*.0014));
 }
 col=min(col,vec3(.80)+.2*(1.-exp(-max(vec3(0.),col-.80)*5.)));col*=1.025-.14*dot(uv,uv);
 frag=vec4(col,1);
}`
