package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Optional;

/** FlightHullPose basis. One local unit = 1/16 block, +Z optical axis, +Y dorsal.
 * Root is halfway up the scanner's collision envelope. The bezel protects the
 * sides of the optical port. Only the glass and front rim take sensor damage. */
public record ScannerRig(Vec3d centre, Quat orientation, double scale) {
    public static final int EYE_HP = 36;
    public static final float GLASS_Z = 7.5f, GLASS_RADIUS = 2.5f;
    public static final float POD_RADIUS = 5.75f;
    public static final float ARM_ANGLE = (float)(Math.PI * 2 / 3);
    private static final Box[] CORE = {
        new Box(-3.7,-3.7,-5,3.7,3.7,4.5),
        new Box(-2.7,-2.7,-7,2.7,2.7,-5),
        new Box(-3.1,-3.1,4.5,3.1,3.1,6.6),
        new Box(-GLASS_RADIUS,-GLASS_RADIUS,6.6,GLASS_RADIUS,GLASS_RADIUS,GLASS_Z)
    };
    private static final Box POD = new Box(POD_RADIUS-1.6,-1.7,-4.75,POD_RADIUS+1.6,1.7,3.75);

    private static Vec3d rotate(Quat rotation,Vec3d p) {
        var q=rotation.rotate(new Vec3(p.x,p.y,p.z));
        return new Vec3d(q.x(),q.y(),q.z());
    }
    public Vec3d world(Vec3d p){return centre.add(rotate(orientation,p.multiply(scale/16)));}
    public Vec3d local(Vec3d p){return rotate(orientation.inverse(),p.subtract(centre)).multiply(16/scale);}

    public boolean hitsOptics(Vec3d p) {
        var l=local(p);
        return l.z>=6.6-1e-5 && l.z<=GLASS_Z+1e-5 &&
            l.x*l.x+l.y*l.y<=GLASS_RADIUS*GLASS_RADIUS+1e-5;
    }
    private static double distanceSquared(Box part,Vec3d a,Vec3d b) {
        if(part.contains(a))return 0;
        var hit=part.raycast(a,b);
        return hit.isPresent()?a.squaredDistanceTo(hit.get()):Double.POSITIVE_INFINITY;
    }
    public Optional<Vec3d> trace(Vec3d start,Vec3d end) {
        var a=local(start);var b=local(end);
        double best=Double.POSITIVE_INFINITY;
        for(var part:CORE)best=Math.min(best,distanceSquared(part,a,b));
        for(int i=0;i<3;i++){
            // Vec3d.rotateZ is clockwise. Pods are mounted counterclockwise in model space.
            best=Math.min(best,distanceSquared(POD,a.rotateZ(ARM_ANGLE*i),b.rotateZ(ARM_ANGLE*i)));
        }
        if(!Double.isFinite(best))return Optional.empty();
        return Optional.of(start.add(end.subtract(start).normalize().multiply(Math.sqrt(best)*scale/16)));
    }
}
