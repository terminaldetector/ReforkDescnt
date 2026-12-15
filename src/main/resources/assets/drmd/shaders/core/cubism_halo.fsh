#version 150

in vec3 eyeRay;
flat in vec4 material;
uniform vec3 EarthEye;
uniform vec3 EarthSun;
uniform vec4 Dimensions;
uniform vec4 ColorModulator;
uniform sampler2D HorizonDepth;
uniform int SurfacePass;
out vec4 fragColor;

// Same 64 x 128 damage cells, surviving trusses and angular chart as EarthHalo.intact.
bool breached(int u, int v, int sector) {
    if (abs(u) <= 36 || float(abs(u)) >= Dimensions.z - 12.0 || (v & 127) < 12 || (u & 63) < 6) return false;
    uint k = uint(u >> 6) * 0x5bd1e995u + uint(v >> 7) * 0x9e3779b9u + uint(sector) * 0x45d9f3bu;
    k ^= k >> 16u;
    k *= 0x7feb352du;
    return int((k ^ (k >> 15u)) & 15u) < (sector == 0 ? 2 : 10);
}

// Details below one pixel dissolve into their parent plate rather than
// turning the whole belt into a shimmering grid. Distances are in blocks.
float band(float delta, float halfWidth, float aa) {
    return 1.0-smoothstep(halfWidth-aa,halfWidth+aa,abs(delta));
}

float seam(float p,float scale) {
    return abs(mod(p+scale*.5,scale)-scale*.5);
}

float noiseCell(vec2 p) {
    uvec2 id=uvec2(ivec2(floor(p)));
    uint h=id.x*0x5bd1e995u + id.y*0x9e3779b9u;
    h=(h^(h>>16u))*0x7feb352du;
    return float((h^(h>>15u))&255u)/255.0;
}

float octagon(vec2 p) {
    vec2 a=abs(p);
    return max(max(a.x,a.y),(a.x+a.y)*.71428571);
}

// Project the standing spindle and docks onto the apron. The shadow shifts
// along the sun's path; contact darkening remains under the concourses.
float apronShade(vec2 q,float direct) {
    vec2 a=abs(q);
    float r=octagon(q);
    vec2 dock=vec2(max(a.x,a.y)-124.0,min(a.x,a.y));
    float base=min(r-28.0,octagon(dock)-22.0);
    float gallery=min(abs(r-147.0),abs(r-77.0));
    gallery=min(gallery,dock.y);
    float shade=(.51+.49*smoothstep(0.0,21.0,base))*
                (.70+.30*smoothstep(6.0,21.0,gallery));
    if (EarthSun.y<=.035 || direct<=.01) return shade;
    vec2 ray=EarthSun.xz/max(.12,EarthSun.y);
    vec2 shift=q+ray*64.0;
    float above=min(abs(octagon(shift)-147.0),
                    min(abs(shift.x),abs(shift.y))+max(0.0,max(abs(shift.x),abs(shift.y))-176.0));
    float hit=band(above,8.0,3.0);
    vec2 canopy=abs(q+ray*134.0);
    hit=max(hit,band(max(abs(max(canopy.x,canopy.y)-124.0)-4.0,min(canopy.x,canopy.y)),28.0,5.0));
    float h=clamp(-dot(ray,q)/max(.0001,dot(ray,ray)),0.0,193.0);
    hit=max(hit,band(octagon(q+ray*h),29.0,3.0));
    return shade*(1.0-.47*hit*direct);
}

// Machined octagonal apron. Copper expansion joints follow the physical
// square plates, with the cardinal lanes continuing under the four piers.
vec3 apron(vec2 q,int sector,float aa,float fine,float direct,inout vec3 glow) {
    vec2 a=abs(q);
    float edge=max(a.x,a.y),lane=min(a.x,a.y),r=octagon(q);
    float tile=noiseCell(q/vec2(32.0,16.0));
    vec3 c=mix(vec3(.20,.255,.28),vec3(.33,.395,.40),tile);
    c*=1.0-.34*fine*band(min(seam(q.x,32.0),seam(q.y,16.0)),.7,aa);
    c=mix(c,vec3(.52,.32,.20),band(seam(edge,32.0),.85,aa)*fine);
    float joint=abs(r-169.0);
    if (sector==0) {
        float moat=min(abs(r-77.0),abs(r-147.0));
        c=mix(c,vec3(.09,.15,.17),band(moat,9.0,aa));
        c=mix(c,vec3(.48,.31,.20),band(moat-9.0,1.65,aa));
        c=mix(c,vec3(.12,.19,.21),band(lane,8.0,aa));
        glow+=vec3(.11,.64,.64)*band(lane-6.0,1.25,aa)*fine;
        glow+=vec3(.95,.49,.12)*band(moat,1.7,aa)*band(seam(edge,16.0),4.0,aa)*fine;
        c*=apronShade(q,direct);
    }
    c=mix(c,vec3(.47,.53,.52),band(joint,2.0,aa));
    c=mix(c,vec3(.075,.13,.16),smoothstep(176.0,180.0,edge));
    float keys=band(edge-186.0,3.75,aa)*band(seam(lane+edge,14.0),3.5,aa)*fine;
    return mix(c,vec3(.74,.43,.10),keys);
}

vec3 beltPlate(vec2 uv,vec3 base,float aa,float fine,float detail,inout vec3 glow) {
    float d=abs(uv.x);
    float bay=seam(uv.y,128.0),rib=seam(uv.x,64.0);
    // Broad ribs separated by grouped, staggered runs of weathered cladding.
    vec2 id=vec2(uv.x,uv.y+floor(uv.x/32.0)*16.0);
    vec3 c=base*mix(1.0,.82+.26*noiseCell(id/vec2(32.0,64.0)),detail);
    vec2 panel=vec2(seam(id.x,32.0),seam(id.y,64.0));
    c*=1.0-.30*fine*band(min(panel.x,panel.y),.7,aa);
    float edge=min(bay,rib);
    c=mix(c,vec3(.075,.123,.14),band(edge,3.4,aa)*detail);
    c=mix(c,vec3(.28,.36,.365),band(edge,1.35,aa)*fine);
    float conduit=seam(uv.x+32.0,128.0);
    c=mix(c,vec3(.11,.19,.195),band(conduit,6.0,aa)*detail);
    c=mix(c,vec3(.38,.26,.175),band(conduit-4.0,1.0,aa)*fine);
    float box=max(rib,bay*.55);
    c=mix(c,vec3(.30,.345,.36),band(box,5.0,aa)*detail);
    glow+=vec3(.18,.60,.51)*band(box,1.9,aa)*fine;
    // A recessed central transit strip with two raised edge rails.
    if (d<46.0+aa) {
        c=mix(c,vec3(.068,.13,.147),band(d,36.0,aa));
        c=mix(c,vec3(.27,.38,.37),band(d-34.0,2.0,aa)*detail);
        c=mix(c,vec3(.69,.40,.10),band(d-31.0,1.0,aa)*detail);
        c=mix(c,vec3(.145,.22,.224),band(d,11.0,aa)*detail);
        glow+=vec3(.12,.78,.73)*band(d,2.5,aa)*mix(.55,band(seam(uv.y,16.0),5.0,aa),fine);
    }
    return c;
}

vec3 station(vec3 p,vec3 n,int kind,vec3 body,float aa,float fine,inout vec3 glow) {
    if (kind==5) {
        glow+=vec3(.27,.72,.71);
        return body*.65;
    }
    vec2 local=abs(p.xz-vec2(Dimensions.y+.5,.5));
    float u=max(local.x,local.y),v=min(local.x,local.y);
    float along=abs(n.x)>abs(n.z) ? p.z : p.x;
    float face=abs(n.y);
    if (kind==16) {
        // Luminous glass over recessed machinery; the station's west wing
        // has warm optical cells, broken remnants on the other arcs stay cold.
        float joint=band(seam(along,8.0),.8,aa)*fine;
        if (p.x>0.0 && p.x<Dimensions.y-55.0 && u<192.0 && v<28.0) {
            float core=band(p.y-102.5,4.0,2.0);
            glow+=mix(vec3(.64,.12,.035),vec3(1.0,.57,.18),core)*(1.0-.65*joint);
        } else glow+=vec3(.05,.20,.25)*(1.0-joint);
        return body;
    }
    if (kind==9) body*=mix(1.0,.25+.75*step(4.0,mod(p.x+p.z,16.0)),fine);
    if (kind==11) body*=mix(1.0,.50+.65*step(2.0,mod(p.x+p.z,4.0)),fine);
    if (kind==13 && n.y>.7) {
        float d=abs(u-264.0);
        body=mix(body,vec3(.13,.19,.205),band(v,9.0,aa));
        body=mix(body,vec3(.71,.41,.095),band(v-9.0,1.6,aa)*fine);
        body*=1.0-.34*band(seam(d,10.0),.9,aa)*fine;
        glow+=vec3(.16,.66,.70)*band(v-8.0,1.0,aa)*fine;
        glow+=vec3(.92,.43,.085)*band(d-29.0,1.2,aa)*band(v,24.0,aa);
        return body;
    }
    if (face>.7) {
        if (kind==14) {
            float rail=min(abs(octagon(local)-(p.y>55.0 ? 147.0:77.0)),v);
            body*=.72+.2*noiseCell(floor(p.xz/12.0));
            body=mix(body,vec3(.16,.215,.24),band(rail,3.0,aa));
            glow+=vec3(.15,.48,.51)*band(rail-5.0,.85,aa)*fine;
        } else if (kind==15) {
            float r=octagon(local);
            body=mix(body,vec3(.71,.35,.145),band(r-40.0,2.0,aa));
            body*=1.0-.54*band(r,20.0,aa);
        } else body*=1.0-.26*fine*band(min(seam(p.x,12.0),seam(p.z,12.0)),.65,aa);
        return body;
    }
    if (kind==4 || kind==10 || kind==12 || kind==14 || kind==15) {
        float deck=mod(p.y,16.0);
        float row=band(deck-8.0,4.9,aa);
        float mullion=band(seam(along,8.0),.9,aa);
        float window=row*(1.0-mullion*fine);
        float seed=noiseCell(vec2(along/8.0,p.y/16.0));
        if (kind==15) window=1.0-.75*mullion;
        vec3 glass=mix(vec3(.027,.069,.093),vec3(.055,.17,.205),seed);
        vec3 tint=seed>.62 ? vec3(1.0,.52,.14) : vec3(.12,.70,.78);
        body=mix(body,glass,window);
        body*=mix(.61,1.0,smoothstep(.25,3.0,deck));
        float stripe=band(deck-2.45,.65,aa);
        body=mix(body,vec3(.66,.34,.145),stripe*fine);
        float activeWindow=step(.44,seed)*band(deck-7.0,2.25,aa);
        glow+=tint*window*(.065+.54*activeWindow*fine);
        if (kind==15) glow+=vec3(.02,.34,.39)*window;
    } else if(kind==8) {
        body=mix(body,vec3(.56,.28,.13),band(seam(p.y+2.5,16.0),.72,aa)*fine);
    }
    return body;
}

void main() {
    vec3 point = EarthEye + eyeRay;
    float distance2 = max(dot(eyeRay, eyeRay), 0.0001);
    vec3 dx = dFdx(eyeRay), dz = dFdy(eyeRay);
    float footprint = max(length(dx), length(dz));
    vec3 area = cross(dx, dz);
    vec3 normal = area * inversesqrt(max(1e-15, dot(area, area)));
    float range = sqrt(distance2);
    gl_FragDepth = gl_FragCoord.z;
    const float span = 1048576.0;
    // The original Cubism globe is drawn at clear depth. Occlude each far-side pixel against
    // the finite segment to its deck, keeping the near-side silhouette over the planet.
    float t = clamp(-dot(EarthEye, eyeRay) / distance2, 0.0, 1.0);
    vec3 closest = EarthEye + t * eyeRay;
    float earth = min(Dimensions.x, length(EarthEye));
    if (t > 0.0 && dot(closest, closest) < earth * earth) discard;
    float nearFade = smoothstep(0.62 * Dimensions.w, Dimensions.w, range);
    if (nearFade <= 0.0) discard;
    int kind=int(material.a*255.0+.5);
    bool deck=kind==1 || kind==2 || kind==6 || kind==7;
    bool bottom=kind==6 || kind==7;
    bool hub=false, wall=false;
    vec2 uv=vec2(0.0),offset=vec2(0.0);
    int sector=0;
    if (deck || kind==3) {
        if (deck && (bottom ? EarthEye.y>=-12.0 : EarthEye.y<=1.0)) discard;
        vec2 cell=floor(point.xz);
        // Four cardinal arcs. Match EarthHalo's integer axes even at the
        // largest radius, without trigonometric drift across a truss seam.
        sector=abs(point.x)>=abs(point.z) ? (point.x>=0.0?0:2) : (point.z>=0.0?1:3);
        vec2 axis=sector==0 ? vec2(1,0) : sector==1 ? vec2(0,1) : sector==2 ? vec2(-1,0) : vec2(0,-1);
        offset=point.xz-round(axis*Dimensions.y)-.5;
        hub=max(abs(offset.x),abs(offset.y))<=192.5;
        uv=vec2(length(point.xz)-Dimensions.y,dot(point.xz,vec2(-axis.y,axis.x)));
        int u=int(length(cell))-int(Dimensions.y);
        int v=int(floor(dot(cell,vec2(-axis.y,axis.x))));
        if (kind==3) {
            if (point.y>1.0 && point.y<14.0 && (v&63)>=5) discard;
        } else if (!hub && footprint<96.0 && breached(u,v,sector)) {
            // Trace to the first inner wall of this torn bay. At grazing angles
            // a thirteen-block section of girder is visible through the opening.
            vec2 slope = vec2(dot(eyeRay.xz,normalize(point.xz)),dot(eyeRay.xz,vec2(-axis.y,axis.x)))
                         / max(abs(eyeRay.y),.00001);
            vec2 spanUV = vec2(64.0,128.0);
            vec2 opening = mod(uv,spanUV);
            vec2 toWall = mix(opening-vec2(6.0,12.0),spanUV-opening,step(vec2(0.0),slope));
            vec2 travel = max(toWall,vec2(0.0))/max(abs(slope),vec2(.00001));
            float depth = min(travel.x,travel.y);
            if (depth > 13.0) discard;
            range += depth*range/max(abs(eyeRay.y),.00001);
            vec2 side = travel.x < travel.y ? normalize(point.xz) : vec2(-axis.y,axis.x);
            normal = vec3(side.x,0.0,side.y) * -sign(dot(eyeRay.xz,side));
            wall=true;
            point+=eyeRay*depth/max(abs(eyeRay.y),.00001);
        }
    }
    // Skip all material work in the private depth pass and on hidden faces.
    if (SurfacePass==1) {
        gl_FragDepth=range/span;
        fragColor=vec4(0.0);
        return;
    }
    if (SurfacePass==2) {
        float front=texelFetch(HorizonDepth,ivec2(gl_FragCoord.xy),0).r;
        if (front<1.0 && range-front*span>max(.002,range*.000001)) discard;
    }
    float shadow=min(0.0,dot(point,EarthSun));
    float lit=smoothstep(Dimensions.x-80.0,Dimensions.x+80.0,length(point-EarthSun*shadow));
    float aa=clamp(footprint*.58,.25,12.0);
    float fine=1.0-smoothstep(1.75,8.0,footprint);
    float detail=1.0-smoothstep(8.0,65.0,footprint);
    vec3 glow=vec3(0.0),body=material.rgb;
    if (wall) {
        body=mix(vec3(.11,.18,.19),vec3(.52,.27,.11),band(abs(point.y+5.5)-4.5,.9,aa));
    } else if (deck) {
        if (bottom) body*=.46;
        else if (hub) body=apron(offset,sector,aa,fine,lit,glow);
        else body=beltPlate(uv,body,aa,fine,detail,glow);
    } else if (kind==3) {
        if (point.y>15.98) glow+=vec3(.09,.68,.62)*band(seam(uv.y,64.0),1.7,aa)*detail;
        if (point.y>13.9 && point.y<15.0) body=vec3(.63,.38,.11);
    } else {
        body=station(point,normal,kind,body,aa,fine,glow);
    }
    // Cool reflected light from the planet, warm sunlit facets and a fine
    // steel highlight. Leave lamps readable during orbital night.
    float facing=max(0.0,dot(normal,EarthSun));
    vec3 sun=vec3(1.0,.947,.87)*lit*(.16+.64*facing);
    vec3 bounce=vec3(.12,.21,.29)*max(0.0,dot(normal,-normalize(point)));
    float highlight=pow(max(0.0,dot(reflect(-EarthSun,normal),-normalize(eyeRay))),24.0);
    vec3 surface=body*(vec3(.18,.21,.25)+sun+bounce);
    surface+=vec3(.12,.137,.142)*lit*highlight*facing;
    fragColor=vec4(surface+glow,nearFade)*ColorModulator;
}
