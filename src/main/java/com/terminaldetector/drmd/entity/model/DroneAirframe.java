package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.ai.AiRole;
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
    public enum Action { FIXED, LENS, EXHAUST, TOOL, DOOR, STRIP_A, STRIP_B, STRIP_C }
    public record Surface(Face face, Action action) {}
    private record Section(List<Surface> close,List<Surface> far,List<Surface> socket){}
    private static final EnumMap<AiRole,DroneAirframe> SHIPS=new EnumMap<>(AiRole.class);
    static {for(var role:AiRole.values())SHIPS.put(role,new DroneAirframe(role));}
    private final Section[] sections=new Section[5];
    private final AiRole role;
    private final int alloy,light;
    private static final int STEEL=0x8798a3,GRAPHITE=0x343f4a,DARK=0x202935;
    public static DroneAirframe forRole(AiRole role){return SHIPS.get(role);}
    public List<Surface> surfaces(int part,boolean detailed,int state){
        var section=sections[part];
        return disabled(state,part)?section.socket:detailed?section.close:section.far;
    }
    private DroneAirframe(AiRole role){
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
            sections[part]=new Section(build(part,true),build(part,false),socket(part));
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
                for(int clamp=0;clamp<3;clamp++){
                    double x=clamp==0?0:clamp==1?-.075:.075;
                    var action=clamp==0?Action.STRIP_A:clamp==1?Action.STRIP_B:Action.STRIP_C;
                    shell(out,band(x,.15,-.108,.031,.028,.8),band(x,.145,.126,.031,.025,.8),
                        0xbaa572,Panel.SPINE,action);
                }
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
