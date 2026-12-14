package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Slot;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRig;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;

/** Metres in FlightHullPose. The four damage counters are stable six-bit fields,
 * independent of the ordinal of AiRole. No per-tick voxelisation or duplicate actor. */
public final class DroneModuleRig {
    public static final int CORE=0, DRIVE=1, OPTICS=2, PORT=3, STARBOARD=4;
    public static final int VERSION=5;
    public static final String ID="service_airframe";
    public static final int HEALTH=48;
    public static final double ROOT=.18, BAY_X=.29;
    private static final Vec3 ZERO=new Vec3(0,0,0);
    private static final EnumMap<AiRole,DroneModuleRig[]> BY_ROLE=new EnumMap<>(AiRole.class);
    private static final EnumMap<Slot,DroneModuleRig[]> ESCORTS=new EnumMap<>(Slot.class);
    private static final EnumMap<FlightEnemyKind,DroneModuleRig> FLIGHT=new EnumMap<>(FlightEnemyKind.class);

    /** Keep a blocker's full articulated box only while its casing remains.
     * A broken part leaves a recessed socket, also used by the dead rig. */
    private final List<RagdollRig.Segment> parts;
    private final Box[] boxes;
    public final double mass;
    private DroneModuleRig(List<RagdollRig.Segment> parts){
        this.parts=List.copyOf(parts);
        boxes=new Box[parts.size()];
        double total=0;
        for(int i=0;i<parts.size();i++){
            var p=parts.get(i);var c=p.restPosition();var h=p.halfExtents();
            total+=p.mass();
            boxes[i]=new Box(c.x()-h.x(),c.y()-h.y(),c.z()-h.z(),c.x()+h.x(),c.y()+h.y(),c.z()+h.z());
        }
        mass=total;
    }
    static {
        for(var role:AiRole.values()){
            AiRole family=switch(role){
                case HEAVY,HEAVY_ELITE -> AiRole.HEAVY_ELITE;
                case INTERCEPTOR,LASER -> AiRole.INTERCEPTOR;
                default -> AiRole.ASSAULT;
            };
            if(BY_ROLE.containsKey(family)){
                BY_ROLE.put(role,BY_ROLE.get(family));
                continue;
            }
            var states=new DroneModuleRig[16];
            for(int disabled=0;disabled<16;disabled++)states[disabled]=build(role,disabled,null);
            BY_ROLE.put(family,states);
            BY_ROLE.put(role,states);
        }
        for(var slot:Slot.values()){
            var states=new DroneModuleRig[16];
            for(int bits=0;bits<16;bits++)states[bits]=build(slot.flightRole(),bits,EscortFrame.of(slot));
            ESCORTS.put(slot,states);
        }
        for(var kind:FlightEnemyKind.values())
            FLIGHT.put(kind,new DroneModuleRig(FlightWreckRig.create(kind,1).segments()));
    }
    private static DroneModuleRig build(AiRole role,int bits,EscortFrame frame){
        var parts=new ArrayList<RagdollRig.Segment>(5);
        double coreMass=switch(role){case HEAVY,HEAVY_ELITE -> 6;case INTERCEPTOR, LASER -> 2.8;default -> 4;};
        parts.add(new RagdollRig.Segment("keel",frame==null?coreMass:frame.keelMass(),
            new Vec3(ROOT,frame==null?ROOT:frame.height(),ROOT),ZERO));
        for(int i=1;i<=4;i++){
            boolean broken=(bits&(1<<(i-1)))!=0;
            double half=broken?.026:i<=2?.109:.101;
            if(frame!=null&&!broken)half=((i==DRIVE?frame.tail():i==OPTICS?frame.nose():frame.span())-ROOT)*.5;
            double side=i==PORT?-1:1;
            var centre=i<=2?new Vec3(0,0,(i==DRIVE?-1:1)*(ROOT+half)):new Vec3(side*(ROOT+half),0,0);
            var extents=broken?(i<=2?new Vec3(.073,.073,half):new Vec3(half,.073,.073))
                :i<=2?new Vec3(.132,.132,half):new Vec3(half,.112,.182);
            if(frame!=null&&!broken)extents=i<=2?new Vec3(.132,Math.min(.132,frame.height()),half)
                :new Vec3(half,frame.finHeight(),frame.chord());
            parts.add(new RagdollRig.Segment(switch(i){case DRIVE->"drive";case OPTICS->"optic";case PORT->"port";default->"starboard";},
                broken?.14:i<=2?.54:frame==null?.72:frame.finMass(),extents,centre));
        }
        return new DroneModuleRig(parts);
    }
    public static int wear(int state,int module){
        return module>=1&&module<=4?Math.min(HEALTH,(state>>>((module-1)*6))&63):0;
    }
    public static int change(int state,int module,int amount){
        if(module<1||module>4)return state;
        int shift=(module-1)*6;
        int value=Math.clamp((long)wear(state,module)+amount,0,HEALTH);
        return (state&~(63<<shift))|(value<<shift);
    }
    public static int valid(int state){
        int result=0;
        for(int i=1;i<=4;i++)result=change(result,i,wear(state,i));
        return result;
    }
    public static boolean disabled(int state,int module){return wear(state,module)==HEALTH;}
    public static DroneModuleRig get(AiRole role,FlightEnemyKind kind,int state){
        return get(role,kind,state,null);
    }
    public static DroneModuleRig get(AiRole role,FlightEnemyKind kind,int state,Slot escort){
        if(kind!=null)return FLIGHT.get(kind);
        int bits=0;
        for(int i=1;i<=4;i++)if(disabled(state,i))bits|=1<<(i-1);
        return (escort==null?BY_ROLE.get(role):ESCORTS.get(escort))[bits];
    }
    public RagdollRig wreck(double scale){
        if(!FlightWreckRig.validScale(scale))throw new IllegalArgumentException("invalid aircraft scale");
        var segments=new ArrayList<RagdollRig.Segment>();
        var joints=new ArrayList<RagdollRig.Joint>();
        for(var p:parts){
            var c=p.restPosition().scaled(scale);
            int i=segments.size();
            segments.add(new RagdollRig.Segment(p.id(),p.mass()*scale*scale*scale,p.halfExtents().scaled(scale),c));
            if(i!=CORE){
                var hinge=c.normalized().scaled(ROOT*scale);
                joints.add(new RagdollRig.Joint(CORE,i,hinge,hinge.minus(c),0));
            }
        }
        return new RagdollRig(segments,joints);
    }
    public static Vec3d local(Vec3d point,Vec3d centre,Quat attitude,double scale){
        var a=attitude.inverse().rotate(new Vec3(point.x-centre.x,point.y-centre.y,point.z-centre.z));
        return new Vec3d(a.x()/scale,a.y()/scale,a.z()/scale);
    }
    public Optional<Vec3d> trace(Vec3d start,Vec3d end,Vec3d centre,Quat attitude,double scale){
        var a=local(start,centre,attitude,scale);
        var b=local(end,centre,attitude,scale);
        double best=Double.POSITIVE_INFINITY;
        for(var box:boxes){
            if(box.contains(a))return Optional.of(start);
            var p=box.raycast(a,b);
            if(p.isPresent())best=Math.min(best,a.squaredDistanceTo(p.get()));
        }
        if(!Double.isFinite(best))return Optional.empty();
        return Optional.of(start.add(end.subtract(start).normalize().multiply(Math.sqrt(best)*scale)));
    }
    public int module(Vec3d local,FlightEnemyKind kind){
        if(kind==null){
            for(int i=1;i<=4;i++)if(boxes[i].expand(1e-5).contains(local))return i;
            return CORE;
        }
        // Existing typed ships use their original cages. A failed circuit darkens
        // the corresponding panel without removing the structural wing/fin.
        if(kind==FlightEnemyKind.TELEPORT_FLYER)return CORE;
        double radius=kind==FlightEnemyKind.JET?.20:kind==FlightEnemyKind.ORB?.225:.215;
        if(Math.abs(local.x)>radius)return local.x<0?PORT:STARBOARD;
        if(Math.abs(local.y)>radius)return CORE;
        if(local.z>boxes[0].maxZ*.72)return OPTICS;
        if(local.z<boxes[0].minZ*.64)return DRIVE;
        return CORE;
    }
}
