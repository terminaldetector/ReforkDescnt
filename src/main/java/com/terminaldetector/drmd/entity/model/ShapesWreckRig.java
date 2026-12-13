package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRig;
import com.terminaldetector.drmd.physics.ragdoll.RagdollSimulation;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;

import java.util.ArrayList;
import java.util.List;

/** Shapes infantry. Local Y points up from the soles, Z along the gaze.
 * Segment centres and joint pivots use the dimensions of the live model in sixteenths. */
public final class ShapesWreckRig {
    public static final String ID = "shapes_infantry";
    public static final int VERSION = 4;
    private static final Vec3 X = new Vec3(1,0,0), Y = new Vec3(0,1,0);
    private ShapesWreckRig() {}

    private static RagdollRig.Segment segment(String name, double mass, double x, double y,
                                               double hx, double hy, double hz, double scale) {
        return new RagdollRig.Segment(name,mass,new Vec3(hx,hy,hz).scaled(scale/16),new Vec3(x,y,0).scaled(scale/16));
    }

    public static RagdollRig create(double scale) {
        if (!FlightWreckRig.validScale(scale)) throw new IllegalArgumentException("infantry scale");
        var parts = List.of(segment("body",4,0,33,4,6,2,scale),
                segment("head",1.5,0,42,4,4,4,scale),
                segment("right_arm",.9,-5,24,1,15,1,scale),
                segment("left_arm",.9,5,24,1,15,1,scale),
                segment("right_leg",1.4,-2,15,1,15,1,scale),
                segment("left_leg",1.4,2,15,1,15,1,scale));
        var joints = new ArrayList<RagdollRig.Joint>();
        for(int i=1;i<parts.size();i++){
            var centre=parts.get(i).restPosition();
            var pivot=new Vec3(centre.x(), (i==1?38:i<=3?37:30)*scale/16,0);
            double swing=i==1?90:i<=3?150:65, twist=i==1?90:i<=3?175:105;
            var limit=new RagdollRig.AngularLimits(Quat.IDENTITY,Quat.IDENTITY,Math.toRadians(swing),
                    -Math.toRadians(twist),Math.toRadians(twist));
            joints.add(new RagdollRig.Joint(0,i,pivot.minus(parts.getFirst().restPosition()),
                    pivot.minus(centre),0,limit));
        }
        return new RagdollRig(parts,joints);
    }

    /** Pose around sockets, retaining the actor's frame and initial velocity for all six parts. */
    public static void pose(RagdollSimulation simulation, boolean armed, double yaw, double pitch, double stride) {
        var torso=simulation.parts().getFirst().body();
        for(var joint:simulation.rig().joints()){
            int i=joint.second();
            boolean arm=i==2||i==3;
            double yawAngle=i==1?yaw:arm&&armed?yaw+(i==2?-.1:.45):0;
            double pitchAngle=i==1?pitch:arm&&armed?pitch-Math.PI*.5:(i==3||i==4?stride:-stride);
            var local=ImmPtlQuaternions.hamiltonProduct(ImmPtlQuaternions.rotationByRadians(Y,-yawAngle),
                    ImmPtlQuaternions.rotationByRadians(X,pitchAngle));
            var rotation=ImmPtlQuaternions.hamiltonProduct(torso.rotation(),local).normalized();
            var pivot=torso.position().plus(torso.rotation().rotate(joint.firstAnchor()));
            simulation.parts().get(i).body().withRotation(rotation).withPosition(pivot.minus(rotation.rotate(joint.secondAnchor())));
        }
    }
}
