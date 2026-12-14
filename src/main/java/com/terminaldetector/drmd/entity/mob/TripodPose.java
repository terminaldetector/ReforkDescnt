package com.terminaldetector.drmd.entity.mob;

import net.minecraft.util.math.Vec3d;

/** Shared two-link inverse kinematics. +Y is up, +Z aft, units are 1% of height.
 * The renderer negates Y, and the server applies the body's yaw and gravity frame.
 * A disabled leg stays attached in the mechanically folded position. */
public record TripodPose(Vec3d hip,Vec3d knee,Vec3d ankle,double yaw) {
    public static TripodPose solve(TripodEntity actor,int i,float fraction){
        var t=actor.tripodClass();
        boolean folded=actor.isStowed();
        boolean broken=actor.legDamage(i)>=1;
        double spoke=i*Math.PI*2/3;
        double sx=Math.sin(spoke),sz=Math.cos(spoke);
        double radius=folded?14*.55/.64:100*t.footRadius()/t.height();
        var shift=folded||broken?Vec3d.ZERO:actor.footTravel(i,fraction).multiply(100./actor.getHeight());
        double lift=folded?0:broken?23:shift.y;
        double hipY=57+actor.heave(fraction);
        double hipX=11.5*sx;
        if(!folded&&actor.underThrust()){
            // Rotate the hip socket about the same 69% carriage pivot as the side pods.
            double roll=actor.tiltZ(),c=Math.cos(roll),s=Math.sin(roll);
            hipY=69-12*c-hipX*s;
            hipX=hipX*c-12*s;
        }
        var hip=new Vec3d(hipX,hipY,11.5*sz);
        if(!folded&&broken)radius=13;
        var ankle=new Vec3d(sx*radius+shift.x,3+lift,sz*radius+shift.z);
        double dx=ankle.x-hip.x,dz=ankle.z-hip.z;
        double yaw=dx*dx+dz*dz<1e-8?spoke:Math.atan2(dx,dz);
        double bend=folded?.7:broken?6:switch(t){
            case LIGHT -> .88;
            case MEDIUM -> 1.6;
            case HEAVY -> 2.1;
            case COLOSSUS -> 2.35;
            case FLYING -> actor.underThrust()?5.2:1.4;
        };
        double kneeY=34+.45*lift+.55*(hipY-57);
        var knee=new Vec3d(ankle.x+Math.sin(yaw)*bend,kneeY,ankle.z+Math.cos(yaw)*bend);
        return new TripodPose(hip,knee,ankle,yaw);
    }
}
