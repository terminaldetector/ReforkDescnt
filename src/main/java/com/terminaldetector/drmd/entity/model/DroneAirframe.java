package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Slot;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh.Face;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh.Panel;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh.Vertex;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static com.terminaldetector.drmd.entity.model.DroneModuleRig.*;
import static com.terminaldetector.drmd.entity.model.FlightEnemyMesh.plated;

/**
 * Original Pool 3 industrial scout variants. All units are blocks. +Z forward.
 * Hull, articulated wreck and the in-world ray use the same five module IDs.
 * The large trim bands use the existing two-state flight_panels material.
 * Each variant is built once and contains no entity, world or animation state.
 */
public final class DroneAirframe {
    public enum Action { FIXED, LENS, EXHAUST, BEACON, TOOL, DOOR, STRIP_A, STRIP_B, STRIP_C }
    public record Surface(Face face, Action action) {}
    private record Section(List<Surface> close,List<Surface> far,List<Surface> socket){}
    private static final EnumMap<AiRole,DroneAirframe> SHIPS=new EnumMap<>(AiRole.class);
    private static final EnumMap<Slot,DroneAirframe> ESCORTS=new EnumMap<>(Slot.class);
    static {
        for(var role:AiRole.values())SHIPS.put(role,new DroneAirframe(role,null));
        for(var slot:Slot.values())ESCORTS.put(slot,new DroneAirframe(slot.flightRole(),slot));
    }
    private final Section[] sections=new Section[5];
    private final AiRole role;
    private final int alloy,light;
    private static final int STEEL=0x8798a3,GRAPHITE=0x343f4a,DARK=0x202935;
    public static DroneAirframe forRole(AiRole role){return SHIPS.get(role);}
    public static DroneAirframe forRole(AiRole role,Slot slot){return slot==null?forRole(role):ESCORTS.get(slot);}
    public List<Surface> surfaces(int part,boolean detailed,int state){
        var section=sections[part];
        return disabled(state,part)?section.socket:detailed?section.close:section.far;
    }
    private DroneAirframe(AiRole role,Slot slot){
        this.role=role;
        alloy=switch(role){
            case MG->0xbc8048;case ARTILLERY,RPG,HEAVY->0xb35639;case HEAVY_ELITE->0x655873;
            case LASER,INTERCEPTOR->0x5393b4;case GRAV->0x8266ad;case SUPPORT->0x67a58d;
            case SEEKER->0xd5c2a4;default->0x81909f;
        };
        light=switch(role){
            case SUPPORT->0x91ff8b;case GRAV,HEAVY_ELITE->0xc798ff;case LASER,INTERCEPTOR->0x65dfff;
            case MG->0xffd17a;case SEEKER->0xf4ffe1;default->0xff754a;
        };
        for(int part=0;part<sections.length;part++)
            sections[part]=slot==null?new Section(build(part,true),build(part,false),socket(part))
                :new Section(escort(slot,part,true),escort(slot,part,false),socket(part));
    }
    private static Vertex v(double x,double y,double z){return new Vertex((float)x,(float)y,(float)z);}
    private static Vertex[] band(double x,double y,double z,double halfWidth,double halfHeight,double ridge){
        return new Vertex[]{v(x-halfWidth,y-halfHeight,z),v(x+halfWidth,y-halfHeight,z),
            v(x+halfWidth*ridge,y+halfHeight,z),v(x-halfWidth*ridge,y+halfHeight,z)};
    }
    private static Vertex[] square(double z,double size){return band(0,0,z,size,size,1);}
    private static void cap(List<Surface> out,Vertex[] row,int tint,Panel panel,Action motion,boolean rear){
        var face=rear?plated(panel,tint,row[3],row[2],row[1],row[0]):plated(panel,tint,row);
        out.add(new Surface(face,motion));
    }
    private static void join(List<Surface> out,Vertex[] back,Vertex[] front,int tint,Panel panel,Action motion){
        for(int i=0;i<4;i++){
            int next=(i+1)&3;
            Panel seam=i==0?Panel.LOWER:i==2?panel:Panel.JUNCTION;
            out.add(new Surface(plated(seam,i==0?GRAPHITE:tint,back[i],back[next],front[next],front[i]),motion));
        }
    }
    private static void shell(List<Surface> out,Vertex[] rear,Vertex[] front,int tint,Panel panel,Action action){
        join(out,rear,front,tint,panel,action);
        cap(out,rear,DARK,Panel.RIM,action,true);
        cap(out,front,STEEL,Panel.RIM,action,false);
    }
    private List<Surface> socket(int index){
        if(index==CORE)return List.of();
        var out=new ArrayList<Surface>();
        if(index==DRIVE||index==OPTICS){
            boolean rear=index==DRIVE;
            shell(out,square(rear?-.2317:.18,.071),square(rear?-.18:.2317,.071),GRAPHITE,Panel.LOUVRE,Action.FIXED);
            cap(out,square(rear?-.2319:.2319,.048),0x732e1e,Panel.RIM,Action.FIXED,rear);
        }else{
            double side=index==PORT?-1:1;
            shell(out,band(side*.206,0,-.072,.025,.071,1),band(side*.206,0,.072,.025,.071,.77),
                0x873926,Panel.LOUVRE,Action.FIXED);
        }
        return List.copyOf(out);
    }
    private static void strips(List<Surface> out){
        for(int clamp=0;clamp<3;clamp++){
            double x=clamp==0?0:clamp==1?-.075:.075;
            var action=clamp==0?Action.STRIP_A:clamp==1?Action.STRIP_B:Action.STRIP_C;
            shell(out,band(x,.15,-.108,.031,.028,.8),band(x,.145,.126,.031,.025,.8),
                0xbaa572,Panel.SPINE,action);
        }
    }

    /** Four carrier frames. Retain the primary hull outline and running lights in PS1 and far LOD.
     * Each wing owns its own lamps and casing, so losing one never blanks its opposite. */
    private List<Surface> escort(Slot slot,int part,boolean detail){
        var out=new ArrayList<Surface>();
        var body=EscortFrame.of(slot);
        boolean tender=slot==Slot.SUPPORT;
        boolean manta=slot==Slot.LASER;
        boolean twin=slot==Slot.MISSILE;
        double h=body.height();
        double baseHeight=Math.min(h*.79,.123);
        if(part==CORE){
            double crown=tender?.134:h;
            var back=band(0,0,-ROOT,.132,baseHeight,.84);
            var aft=band(0,0,-.081,ROOT,crown*.86,1);
            var beam=band(0,0,.049,ROOT,crown*.94,1);
            var bow=band(0,0,ROOT,.132,baseHeight,.84);
            join(out,back,aft,STEEL,Panel.SPINE,Action.FIXED);
            join(out,aft,beam,GRAPHITE,Panel.JUNCTION,Action.FIXED);
            join(out,beam,bow,alloy,Panel.BROW,Action.FIXED);
            cap(out,back,GRAPHITE,Panel.NECK,Action.FIXED,true);
            cap(out,bow,GRAPHITE,Panel.NECK,Action.FIXED,false);
            if(tender&&detail)strips(out);
            // A common recessed keel and numbered, luminous bars under the flying group.
            if(detail){
                shell(out,band(0,-crown*.78,-.12,.093,.19*crown,.89),
                    band(0,-crown*.78,.125,.071,.19*crown,.89),DARK,Panel.LOWER,Action.FIXED);
                for(int bar=0;bar<=slot.ordinal();bar++){
                    double z=(bar-slot.ordinal()*.5)*.047;
                    var f=plated(Panel.OPTIC,light,v(-.049,-crown*.98,z-.012),v(.049,-crown*.98,z-.012),
                        v(.049,-crown*.98,z+.012),v(-.049,-crown*.98,z+.012));
                    out.add(new Surface(f,Action.BEACON));
                }
            }
        }else if(part==DRIVE){
            double z=-body.tail();
            double w=manta?.125:twin?.076:.104;
            double r=manta?.046:twin?.116:.086;
            shell(out,band(0,0,z+.006,w,r,.86),band(0,0,-ROOT,.132,baseHeight,.84),GRAPHITE,Panel.LOUVRE,Action.FIXED);
            int count=manta?1:tender?3:2;
            for(int j=0;j<count;j++){
                double offset=(j-(count-1)*.5)/count*1.72;
                double x=twin?0:offset*w,y=twin?offset*r:0;
                double dx=w*.73/(twin?1:count),dy=r*.75/(twin?count:1);
                if(detail)cap(out,band(x,y,z+.004,dx*1.14,dy*1.12,.86),STEEL,Panel.RIM,Action.FIXED,true);
                cap(out,band(x,y,z+.001,dx,dy,.86),light,Panel.DRIVE,Action.EXHAUST,true);
            }
        }else if(part==OPTICS){
            double z=body.nose();
            double w=manta?.048:tender?.085:.12;
            double r=manta?.047:twin?.094:.073;
            shell(out,band(0,0,ROOT,.132,baseHeight,.84),band(0,0,z-.005,w,r,.89),DARK,Panel.BROW,Action.FIXED);
            if(twin||tender){
                cap(out,band(0,0,z-.002,.044,.044,1),light,Panel.EYE,Action.LENS,false);
                if(detail)cap(out,band(0,0,z,.031,.012,1),GRAPHITE,Panel.NECK,Action.LENS,false);
            }else cap(out,band(0,0,z-.001,w*.81,r*.38,.93),light,Panel.OPTIC,Action.FIXED,false);
        }else{
            double side=part==PORT?-1:1;
            double x=(ROOT+body.span())*.5;
            double w=x-ROOT,r=body.finHeight(),z=body.chord();
            // The coupling projects out of the flat waist into every working
            // suspension. Leave the shorter burnt stub when that section is lost.
            shell(out,band(side*.216,0,-.068,.036,.039,1),band(side*.216,0,.038,.036,.039,1),
                GRAPHITE,Panel.JUNCTION,Action.FIXED);
            switch(slot){
                case GUNNER -> {
                    // Low ram shoulders form an uninterrupted armoured brow.
                    var back=band(side*x,.013,-z+.002,w*.84,.084,.78);
                    var beam=band(side*x,0,z*.66,w,r,.68);
                    var front=band(side*x,-.018,z-.003,w*.91,.067,.75);
                    join(out,back,beam,alloy,Panel.MANEUVER,Action.FIXED);
                    join(out,beam,front,STEEL,Panel.BROW,Action.FIXED);
                    cap(out,back,DARK,Panel.RIM,Action.FIXED,true);
                    cap(out,front,STEEL,Panel.RIM,Action.FIXED,false);
                    cap(out,band(side*x,-.014,z,w*.55,.014,.82),light,Panel.OPTIC,Action.BEACON,false);
                    if(detail)for(int n=-1;n<=1;n++)cap(out,
                        band(side*x,n*.04+.012,-z,.041,.009,1),GRAPHITE,Panel.LOUVRE,Action.FIXED,true);
                }
                case MISSILE -> {
                    // A deep forked twin-tail, legible looking down or from behind.
                    shell(out,band(side*x,0,-z+.005,w,r,.71),band(side*x,0,z-.002,w*.73,.083,.95),
                        alloy,Panel.SPINE,Action.FIXED);
                    for(int k:new int[]{-1,1}){
                        cap(out,band(side*x,k*.148,-z,.029,.036,.79),light,Panel.DRIVE,Action.EXHAUST,true);
                        if(detail)cap(out,band(side*x,k*.052,z,.031,.014,.89),GRAPHITE,Panel.RIM,Action.FIXED,false);
                    }
                }
                case LASER -> {
                    // Swept arrowhead cut from one continuous foil.
                    var a=band(side*(body.span()-.06),-.019,-z+.004,.06,.035,.68);
                    var b=band(side*x,0,-.049,w,r,.94);
                    var c=band(side*(ROOT+.042),.025,z,.042,.018,.71);
                    join(out,a,b,STEEL,Panel.TRAILING,Action.FIXED);
                    join(out,b,c,alloy,Panel.MANEUVER,Action.FIXED);
                    cap(out,a,GRAPHITE,Panel.RIM,Action.FIXED,true);
                    cap(out,c,GRAPHITE,Panel.RIM,Action.FIXED,false);
                    cap(out,band(side*(body.span()-.06),-.019,-z,.036,.016,.8),light,Panel.DRIVE,Action.EXHAUST,true);
                }
                case SUPPORT -> {
                    // Open service yokes with articulated tips and a visible space between the jaws.
                    shell(out,band(side*x,0,-z,w*.88,.068,.83),band(side*x,0,-.025,w,r,.91),
                        alloy,Panel.JUNCTION,Action.FIXED);
                    for(int k:new int[]{-1,1}){
                        shell(out,band(side*(x+.024),k*.089,-.055,.051,.04,.83),
                            band(side*(x-.019),k*.063,z-.025,.041,.024,.87),STEEL,Panel.NECK,Action.TOOL);
                        cap(out,band(side*(x-.019),k*.063,z-.023,.026,.014,.85),light,Panel.OPTIC,Action.TOOL,false);
                    }
                }
            }
        }
        return List.copyOf(out);
    }

    private List<Surface> build(int part,boolean detail){
        var out=new ArrayList<Surface>();
        if(part==CORE){
            boolean square=role==AiRole.ASSAULT;
            boolean broad=role==AiRole.HEAVY||role==AiRole.HEAVY_ELITE;
            boolean thin=role==AiRole.LASER||role==AiRole.INTERCEPTOR;
            double h=thin?.105:broad||square?.178:.147;
            var stern=band(0,0,-ROOT,square?ROOT:.121,square?h:h*.72,square?1:.75);
            var bow=band(0,0,square?.178:ROOT,square?ROOT:.121,square?h:h*.76,square?1:.84);
            var mid=band(0,0,broad?-.08:.023,ROOT,h,square?1:broad?.88:.73);
            // The bare side walls remain closed under the separately moving pods.
            join(out,stern,mid,alloy,Panel.SPINE,Action.FIXED);
            join(out,mid,bow,alloy,Panel.BROW,Action.FIXED);
            cap(out,stern,GRAPHITE,Panel.NECK,Action.FIXED,true);
            cap(out,bow,GRAPHITE,Panel.RIM,Action.FIXED,false);
            if(detail&&role==AiRole.SUPPORT){
                // Three capped repair strips on the dorsal spine. A strip stays with
                // this part through a crash until a passing technician takes it.
                strips(out);
            }
            if(detail&&square){
                for(int side:new int[]{-1,1})
                    cap(out,band(0,side*.147,.1795,.123,.014,1),light,Panel.OPTIC,Action.FIXED,false);
            }
        }else if(part==DRIVE){
            var intake=band(0,0,-.393,.107,.089,.82);
            shell(out,intake,band(0,0,-ROOT,.131,.123,.78),STEEL,Panel.LOUVRE,Action.FIXED);
            if(detail)for(int side:new int[]{-1,1})
                cap(out,band(side*.047,0,-.395,.029,.058,.76),light,Panel.DRIVE,Action.EXHAUST,true);
        }else if(part==OPTICS){
            boolean dual=role==AiRole.HEAVY||role==AiRole.HEAVY_ELITE||role==AiRole.MG;
            var rim=band(0,0,.353,.113,dual?.058:.096,.86);
            shell(out,band(0,0,ROOT,.128,.118,.87),rim,GRAPHITE,Panel.BROW,Action.FIXED);
            if(detail){
                if(dual)for(int side:new int[]{-1,1})
                    cap(out,band(side*.046,0,.355,.029,.029,1),light,Panel.OPTIC,Action.FIXED,false);
                else{
                    shell(out,square(.354,.068),square(.39,.055),STEEL,Panel.NECK,Action.LENS);
                    cap(out,square(.392,.039),light,Panel.EYE,Action.LENS,false);
                }
            }
        }else{
            double side=part==PORT?-1:1;
            double x=side*BAY_X;
            switch(role){
                case INTERCEPTOR,LASER->{
                    // Swept foil, forward emitter and a recessed amber heat sink.
                    boolean swept=role==AiRole.INTERCEPTOR;
                    shell(out,band(x,-.016,swept?-.179:-.095,.091,swept?.053:.085,.78),
                        band(side*.244,.014,swept?.025:.112,.062,.038,.8),
                        alloy,Panel.MANEUVER,Action.FIXED);
                    if(detail){
                        shell(out,band(side*.24,.014,swept?.015:.10,.034,.028,1),band(side*.24,.014,.179,.024,.018,1),
                            STEEL,Panel.LOUVRE,Action.TOOL);
                        cap(out,band(side*.24,.014,.18,.018,.012,1),light,Panel.OPTIC,Action.TOOL,false);
                    }
                }
                case GRAV,SUPPORT->{
                    shell(out,band(x,0,-.114,.075,.079,.85),band(x,0,.025,.091,.091,.88),
                        alloy,Panel.MANEUVER,Action.FIXED);
                    int n=role==AiRole.GRAV?1:2;
                    for(int i=0;i<n;i++){
                        double y=n==1?0:i==0?-.057:.057;
                        double h=n==1?.056:.026;
                        var tip=band(side*.232,y,.157,.032,h*.71,.57);
                        shell(out,band(side*.314,y,.006,.04,h,.81),tip,STEEL,Panel.NECK,Action.TOOL);
                        if(detail)cap(out,band(side*.232,y,.158,.018,h*.49,.66),light,Panel.OPTIC,Action.TOOL,false);
                    }
                }
                case HEAVY,HEAVY_ELITE,ARTILLERY,RPG,SEEKER->{
                    boolean heavy=role==AiRole.HEAVY||role==AiRole.HEAVY_ELITE;
                    boolean single=role==AiRole.RPG||role==AiRole.SEEKER;
                    double w=heavy?.091:single?.064:.072,h=heavy?.11:single?.064:.081;
                    shell(out,band(x,0,role==AiRole.SEEKER?-.087:-.164,w,h,.8),
                        band(x,0,.084,w,h,role==AiRole.HEAVY_ELITE?.52:.88),alloy,Panel.MANEUVER,Action.FIXED);
                    if(detail){
                        for(int i=0;i<(single?1:2);i++){
                            double y=single?0:(i==0?-1:1)*h*.48;
                            shell(out,band(x,y,.085,.041,.033,.88),band(x,y,.155,.024,.019,.91),
                                STEEL,Panel.SPINE,Action.TOOL);
                            cap(out,band(x,y,.156,.013,.013,.83),light,Panel.OPTIC,Action.TOOL,false);
                        }
                        cap(out,band(x,0,.169,w*.88,h*.93,.87),alloy,Panel.LOUVRE,Action.DOOR,false);
                    }
                }
                case MG->{
                    shell(out,band(x,.016,-.156,.091,.09,.69),band(x,0,.047,.066,.064,.8),alloy,Panel.LOUVRE,Action.FIXED);
                    if(detail)for(int i=0;i<2;i++){
                        double y=i==0?-.031:.031;
                        shell(out,band(x,y,.025,.029,.024,1),band(x,y,.179,.022,.02,1),
                            GRAPHITE,Panel.SPINE,Action.TOOL);
                        cap(out,band(x,y,.18,.011,.012,1),light,Panel.OPTIC,Action.TOOL,false);
                    }
                }
                default->{
                    shell(out,band(side*.235,0,-.111,.055,.058,1),band(side*.254,0,.117,.074,.074,1),alloy,Panel.JUNCTION,Action.FIXED);
                    if(detail)cap(out,band(side*.254,0,.118,.041,.041,1),light,Panel.EYE,Action.LENS,false);
                }
            }
        }
        return List.copyOf(out);
    }
}
