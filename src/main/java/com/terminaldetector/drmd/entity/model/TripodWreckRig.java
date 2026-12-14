package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRig;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodPose;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.physics.ragdoll.RagdollSimulation;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;

import java.util.ArrayList;

/** Up to seven rigid parts, with canonical slots retained across physical separation.
 * The standing model's feet define the local origin even for an isolated leg. */
public final class TripodWreckRig {
    public static final int VERSION = 3, SECTION_VERSION = 6;
    // Bits 0..2 select complete thigh/shin pairs, bit 3 selects the chassis.
    // A standalone pair has no hip joint. No disconnected bodies in one rig.
    public static final int CHASSIS=8, FULL=15;
    public static boolean validSections(int mask){
        return mask>0&&mask<=FULL&&((mask&CHASSIS)!=0||Integer.bitCount(mask)==1);
    }
    public static int partCount(int mask){
        if(!validSections(mask))throw new IllegalArgumentException("invalid tripod sections");
        return ((mask&CHASSIS)==0?0:1)+2*Integer.bitCount(mask&7);
    }
    /** Compact simulation indices must never become model indices directly.
     * For example a detached third leg uses render slots 5,6 and solver slots 0,1. */
    public static int modelSlot(int mask,int part){
        if(part<0||part>=partCount(mask))throw new IndexOutOfBoundsException(part);
        if((mask&CHASSIS)!=0){
            if(part==0)return 0;
            part--;
        }
        for(int i=0;i<3;i++)if((mask&1<<i)!=0){
            if(part<2)return 1+i*2+part;
            part-=2;
        }
        throw new IllegalStateException("unmapped tripod part");
    }

    private static double massUnit(TripodClass type){return type.mass()/(32+type.ordinal()*5+3*(4+3));}
    public static double carriedMass(TripodClass type,int missing){
        return type.mass()-Integer.bitCount(missing&7)*7*massUnit(type);
    }
    public static final String ID = "tripod";
    public static final float HORIZONTAL = .96f, VERTICAL = .96f;
    private static final double X = HORIZONTAL / 16.0, Y = VERTICAL / 16.0;
    private TripodWreckRig() {}

    public static int variant(double scale) {
        double height=scale*6;
        if(Math.abs(height-16)<.001)return TripodClass.FLYING.ordinal();
        return height<15?0:height<27.5?1:height<42.5?2:3;
    }

    public static double yaw(int leg) { return Math.PI * 2 * leg / 3; }

    /** Match the live telescoping links in their planted, neutral stance. */
    public static double radius(int variant) {
        var type=TripodClass.byIndex(variant);
        return type.footRadius()*100/type.height();
    }

    public static Vec3 pivot(int index,int variant) {
        if (index == 0) return new Vec3(0,69*Y,0);
        double angle = yaw((index-1)/2);
        Vec3 radial = new Vec3(Math.sin(angle),0,-Math.cos(angle));
        if (index%2 == 1) return radial.scaled(11.5*X).plus(new Vec3(0,57*Y,0));
        return radial.scaled(radius(variant)*1.04*X).plus(new Vec3(0,34*Y,0));
    }

    /** Transfer the last load-bearing or folded leg directions. Rigid links
     * keep their rest length. Resolve parent first to start at zero joint error. */
    public static void pose(RagdollSimulation sim,TripodEntity actor,int mask) {
        if(sim.parts().size()!=partCount(mask))throw new IllegalArgumentException("mismatched tripod rig");
        var frame=sim.parts().getFirst().body().rotation();
        double scale=actor.getHeight()/6f;
        var origin=new Vec3(actor.getX(),actor.getY(),actor.getZ())
            .plus(frame.rotate(new Vec3(0,actor.heave(1)*scale*Y,0)));
        int cursor=0;
        if((mask&CHASSIS)!=0){
            var chassis=sim.parts().get(cursor++);
            chassis.body().withPosition(origin.plus(frame.rotate(chassis.segment().restPosition())));
        }
        int variant=variant(scale);
        for(int i=0;i<3;i++)if((mask&1<<i)!=0){
            var pose=TripodPose.solve(actor,i,1);
            var anchor=origin.plus(frame.rotate(pivot(1+2*i,variant).scaled(scale)));
            for(int link=0;link<2;link++){
                var child=sim.parts().get(cursor++);
                var axis=link==0?pose.knee().subtract(pose.hip()):pose.ankle().subtract(pose.knee());
                var local=new Vec3(axis.x,axis.y,-axis.z).normalized();
                var rest=child.segment().restPosition().minus(pivot(1+2*i+link,variant).scaled(scale));
                var turn=PortalTransform.rotationBetween(rest.normalized(),local);
                var world=ImmPtlQuaternions.hamiltonProduct(frame,turn).normalized();
                var half=world.rotate(rest);
                child.body().withRotation(world).withPosition(anchor.plus(half));
                anchor=anchor.plus(half.scaled(2));
            }
        }
        // Include rotation of the hip at separation. A portal resets previous yaw,
        // so a discontinuity cannot turn into an unbounded tangential impulse.
        if(actor.age>0){
            double speed=-Math.toRadians(net.minecraft.util.math.MathHelper.wrapDegrees(actor.bodyYaw-actor.prevBodyYaw))*20;
            var omega=frame.rotate(new Vec3(0,Math.clamp(speed,-3.,3.),0));
            var centre=(mask&CHASSIS)!=0?sim.centreOfMass():origin;
            for(var part:sim.parts()){
                var body=part.body();
                body.withAngularVelocity(omega);
                body.withLinearVelocity(body.linearVelocity().plus(omega.cross(body.position().minus(centre))));
            }
        }
    }

    public static RagdollRig create(double scale){return create(scale,FULL);}

    public static RagdollRig create(double scale,int mask) {
        if(!validSections(mask))throw new IllegalArgumentException("invalid tripod sections");
        if (!FlightWreckRig.validScale(scale)) throw new IllegalArgumentException("invalid tripod scale");
        var parts = new ArrayList<RagdollRig.Segment>();
        var joints = new ArrayList<RagdollRig.Joint>();
        int variant=variant(scale);
        var type=TripodClass.byIndex(variant);
        // Distribute the carrier's actual manifest mass over the chassis and six links.
        double massScale=massUnit(type);
        double wingRadius=switch(variant){case 0->20;case 1->23;case 2->27;case 4->41;default->29;};
        if((mask&CHASSIS)!=0)parts.add(new RagdollRig.Segment("tripod_chassis",(32+variant*5)*massScale,
            new Vec3(wingRadius*X,21.5*Y,15*X).scaled(scale),new Vec3(0,78.5*Y,0).scaled(scale)));
        for (int leg=0;leg<3;leg++) {
            if((mask&1<<leg)==0)continue;
            int base=parts.size();
            int upper=1+2*leg;
            var hip=pivot(upper,variant);
            var knee=pivot(upper+1,variant);
            double yaw=yaw(leg);
            var foot=new Vec3(Math.sin(yaw),0,-Math.cos(yaw)).scaled(radius(variant)*X);
            var frame=PortalTransform.rotationBetween(new Vec3(1,0,0),new Vec3(Math.cos(yaw),0,Math.sin(yaw)));
            for(int i=0;i<2;i++) {
                Vec3 top=i==0?hip:knee, end=i==0?knee:foot;
                Vec3 delta=top.minus(end).scaled(.5);
                double radius=i==0?.26:.43;
                var half=new Vec3(Math.abs(delta.x())+radius,delta.y(),Math.abs(delta.z())+radius);
                Vec3 centre=top.plus(end).scaled(.5*scale);
                parts.add(new RagdollRig.Segment((i==0?"thigh_":"shin_")+leg,(i==0?4:3)*massScale,half.scaled(scale),centre));
                if(i==0&&(mask&CHASSIS)==0)continue;
                int parent=i==0?0:base;
                Vec3 pivot=top.scaled(scale);
                var limits=new RagdollRig.AngularLimits(frame,frame,Math.toRadians(i==0?45:20),
                    Math.toRadians(i==0?-60:-105),Math.toRadians(i==0?65:30));
                joints.add(new RagdollRig.Joint(parent,base+i,pivot.minus(parts.get(parent).restPosition()),
                    pivot.minus(centre),0,limits));
            }
        }
        return new RagdollRig(parts,joints);
    }
}
