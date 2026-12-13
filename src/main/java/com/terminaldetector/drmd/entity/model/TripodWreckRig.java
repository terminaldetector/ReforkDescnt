package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRig;
import com.terminaldetector.drmd.entity.mob.TripodClass;

import java.util.ArrayList;

/** Seven rigid parts in one wreck. The standing model's feet define the local origin. */
public final class TripodWreckRig {
    public static final int VERSION = 3;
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

    public static RagdollRig create(double scale) {
        if (!FlightWreckRig.validScale(scale)) throw new IllegalArgumentException("invalid tripod scale");
        var parts = new ArrayList<RagdollRig.Segment>();
        var joints = new ArrayList<RagdollRig.Joint>();
        int variant=variant(scale);
        var type=TripodClass.byIndex(variant);
        // Distribute the carrier's actual manifest mass over the chassis and six links.
        double massScale=type.mass()/(32+variant*5+3*(4+3));
        double wingRadius=switch(variant){case 0->20;case 1->23;case 2->27;case 4->41;default->29;};
        parts.add(new RagdollRig.Segment("tripod_chassis",(32+variant*5)*massScale,
            new Vec3(wingRadius*X,21.5*Y,15*X).scaled(scale),new Vec3(0,78.5*Y,0).scaled(scale)));
        for (int leg=0;leg<3;leg++) {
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
                int parent=i==0?0:upper;
                Vec3 pivot=top.scaled(scale);
                var limits=new RagdollRig.AngularLimits(frame,frame,Math.toRadians(i==0?45:20),
                    Math.toRadians(i==0?-60:-105),Math.toRadians(i==0?65:30));
                joints.add(new RagdollRig.Joint(parent,upper+i,pivot.minus(parts.get(parent).restPosition()),
                    pivot.minus(centre),0,limits));
            }
        }
        return new RagdollRig(parts,joints);
    }
}
