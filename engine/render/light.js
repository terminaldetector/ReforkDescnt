export const fragment = `#version 300 es
precision highp float;
precision highp int;
precision highp usampler3D;
precision highp usampler2D;
out vec4 frag;
uniform usampler3D pool;
uniform usampler2D pages,octants;
uniform float magnification;
uniform vec3 inspect;
uniform vec4 tint[24];
uniform highp sampler2D tree;
uniform mat3 view;
uniform ivec2 gates;
uniform vec4 lamps[16];
uniform vec3 energy[16];
uniform int lit,selected,square;
uniform vec4 brushCell;
vec4 meta(int i,int j){return texelFetch(tree,ivec2(j,i),0);}
mat3 local(int i){return mat3(meta(i,3).xyz,meta(i,4).xyz,meta(i,5).xyz);}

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
 return k<0||k>=32767?0.:float(sampleCell(k,c)>0);
}
struct Hit{float t;int i;int m;vec3 n;ivec3 c;vec3 uv;};
vec3 axisMin(vec3 d){
 return d.x<=min(d.y,d.z)?vec3(1,0,0):d.y<=d.z?vec3(0,1,0):vec3(0,0,1);
}
// Descend the sparse octree, then cross the whole empty leaf in one step.
// The local start is rebased to the current cell for submillimetre precision.
int refine(int root,vec3 start,vec3 d,vec3 invD,float stop,inout float t,inout vec3 side,out vec3 uv){
 vec3 pos=start+d*t;
 float along=0.;
 vec3 signD=sign(d);
 for(int visit=0;visit<12289;visit++){
  vec3 p=clamp(pos+d*(along+.000025),vec3(0.),vec3(.9999999));
  vec3 lo=vec3(0.);
  float width=1.;
  int ref=root;
  for(int level=0;level<12;level++){
   if(ref<256)break;
   width*=.5;
   ivec3 bit=ivec3(step(lo+width,p));
   lo+=vec3(bit)*width;
   int entry=(ref-256)*8+bit.x+2*bit.y+4*bit.z;
   ref=int(texelFetch(octants,ivec2(entry&1023,entry>>10),0).r);
  }
  if(ref!=0){
   uv=clamp((pos+d*along-lo)/width,0.,1.);
   t+=along;
   return ref;
  }
  vec3 edge=lo+max(signD,0.)*width;
  vec3 distances=(edge-pos)*invD;
  side=axisMin(distances);
  along=max(along+.000004,dot(side,distances));
  if(t+along>=stop-.000003)break;
 }
 return 0;
}
Hit trace(vec3 eye,vec3 rd,float limit,bool shadow){
 Hit best=Hit(limit,-1,0,vec3(0),ivec3(0),vec3(0));
 int idx=0;
 vec3 invDir=1./mix(rd,vec3(1e-10),lessThan(abs(rd),vec3(1e-10)));
 for(int it=0;it<255;it++){
  if(idx>=count)break;
  vec4 lower=meta(idx,6),upper=meta(idx,7);
  vec3 b0=(lower.xyz-eye)*invDir,b1=(upper.xyz-eye)*invDir;
  vec3 l=min(b0,b1),h=max(b0,b1);
  if(max(max(l.x,l.y),max(l.z,0.))>=min(min(h.x,h.y),min(h.z,best.t))){
   idx=int(lower.w);continue;
  }
  idx++;
  int i=int(upper.w);
  if(i<0)continue;
  vec4 org=meta(i,0);
  mat3 basis=local(i);
  vec3 o=basis*(eye-org.xyz)*org.w;
  vec3 d=basis*rd;
  d=mix(d,vec3(.0000001),lessThan(abs(d),vec3(.0000001)));
  vec3 r=1./d;
  vec3 a=(meta(i,1).xyz-o)*r,b=(meta(i,2).xyz-o)*r;
  vec3 mn=min(a,b),mx=max(a,b);
  float nearT=max(0.,max(max(mn.x,mn.y),mn.z));
  float farT=min(best.t*org.w,min(min(mx.x,mx.y),mx.z));
  if(farT<=nearT)continue;
  vec3 signD=sign(d),positive=max(signD,0.);
  vec3 side=axisMin(-mn);
  // Two-level DDA, t in local cells. Never march by a guessed distance.
  for(int j=0;j<52;j++){
   if(nearT>=farT)break;
   ivec3 c=ivec3(floor(o+d*(nearT+.0006)));
   ivec3 ch=c>>4;
   int k=brick(i,c);
   if(k<0)break;
   bool vacant=k>=32767;
   int shift=vacant?((k+1)&15):4;
   vec3 edge=vec3((c>>shift)<<shift)+positive*float(1<<shift);
   vec3 exitT=(edge-o)*r;
   float end=min(farT,min(exitT.x,min(exitT.y,exitT.z)));
   if(!vacant){
    vec3 steps=(vec3(c)+positive-o)*r;
    for(int h=0;h<49;h++){
     if(nearT>=end||any(notEqual(c>>4,ch)))break;
     int m=sampleCell(k,c);
     vec3 faceUV=clamp(o+nearT*d-vec3(c),0.,1.);
     if(m>=256)m=refine(m,o-vec3(c),d,r,min(end,min(steps.x,min(steps.y,steps.z))),nearT,side,faceUV);
     if(m>0){
      best=Hit(nearT/org.w,i,m,-signD*side,c,faceUV);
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
 return smoothstep(.975,1.,f)*(1.-smoothstep(0.,.3,length(fract(p)-.5)));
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
 vec3 eye=vec3(0.);
 float distanceSoFar=0.;
 Hit hit;
 for(int hop=0;hop<4;hop++){
  float limit=5000.-distanceSoFar;
  int gate=-1;
  if(gates.x>=0&&hop<3)for(int j=0;j<2;j++){
   int src=gates[j];
   vec4 center=meta(src,0);
   vec3 ro=local(src)*(eye-center.xyz),d=local(src)*rd;
   float t=-ro.z/d.z;
   if(t>.00001&&t<limit&&length((ro+d*t).xy)*center.w<=8.6){
    limit=t;gate=j;
   }
  }
  hit=trace(eye,rd,limit,false);
  if(hit.i>=0||gate<0)break;
  int src=gates[gate],dst=gates[1-gate];
  mat3 turn=transpose(local(dst))*mat3(-1,0,0,0,1,0,0,0,-1)*local(src);
  eye=meta(dst,0).xyz+turn*(eye+rd*limit-meta(src,0).xyz);
  rd=turn*rd;
  distanceSoFar+=limit;
 }
 vec3 col;
 float emission=0.;
 if(hit.i<0)col=sky(rd);
 else{
  int i=hit.i;
  vec3 n=transpose(local(i))*hit.n;
  vec4 org=meta(i,0);
  vec3 pt=eye+rd*hit.t;
  float range=hit.t+distanceSoFar;
  vec4 mat=tint[hit.m];
  emission=mat.a;
  float l=max(dot(n,sun),0.);
  if(l>0.&&mat.a==0.&&trace(pt+n*(.002/org.w),sun,120.,true).i>=0)l=0.;
  float ao=1.;
  vec3 cell=vec3(hit.c);
  if(hit.t*org.w<100.){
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
  vec3 ambient=vec3(.36,.43,.60)+vec3(.10,.14,.16)*bounce+max(0.,-bounce)*vec3(.26,.11,.07);
  vec3 lamp=vec3(.56,.64,.68)*max(0.,dot(-rd,n))/(1.+.037*range*range);
  vec3 light=ambient+vec3(.82,.71,.55)*l+lamp;
  vec3 glow=vec3(0.);
  for(int j=0;j<16;j++){
   if(j>=lit)break;
   vec3 delta=lamps[j].xyz-pt;
   float r=length(delta);
   float falloff=max(0.,1.-r/lamps[j].w);
   glow+=energy[j]*(falloff*falloff)*(.16+.84*max(dot(delta,n)/(r+.001),0.));
  }
  light+=glow*.92;
  col=mat.rgb*light*ao*(1.+grain*.125)+glow*.15;
  col+=vec3(.04,.035,.065)*(1.-l);
  if(mat.a>0.)col=mat.rgb*1.14+vec3(.04);
  if(meta(i,1).w>0.)col+=vec3(1.,.19,.1)*meta(i,1).w;
  float mist=(1.-exp(-.009*range))*air;
  col=mix(col,skyColor,mist*.67*exp(-max(dot(rd,zenith),0.)*4.));
  col+=vec3(.14,.22,.33)*(1.-exp(-hit.t*.0014));
  if(i==selected){
    vec3 coord=local(i)*(pt-org.xyz)*org.w*magnification;
    vec3 cursor=floor(coord-hit.n*.125);
    vec3 dp=abs(cursor-brushCell.xyz);
    float r=square==1?max(max(dp.x,dp.y),dp.z):length(dp);
    vec3 edge=abs(fract(coord)-.5)*(1.-abs(hit.n));
    float border=smoothstep(.39,.5,max(edge.x,max(edge.y,edge.z)));
    bool micro=dot(inspect,inspect)>.5;
    if(micro){
     // Surface relief measured in units of the selected subdivision.
     float dz=dot(cursor-brushCell.xyz,inspect);
     float shade=mix(.16,1.,smoothstep(-7.,6.,dz));
     col=mix(col,mat.rgb,.75)*shade*(.65+.35*abs(dot(hit.n,inspect)));
     col*=1.-.26*border;
     emission=0.;
    }
    if(r<=brushCell.w+.25){
     col=mix(col,vec3(.29,1.,.79),(micro?.08:.24)+.52*border);
    }
  }
 }
 col=min(col,vec3(.80)+.2*(1.-exp(-max(vec3(0.),col-.80)*5.)));col*=1.025-.14*dot(uv,uv);
 frag=vec4(col,emission);
}`
