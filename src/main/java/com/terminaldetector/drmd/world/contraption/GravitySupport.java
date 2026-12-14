package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import net.minecraft.util.math.Box;

import java.util.Arrays;

/**
 * A fixed body can balance a purely normal load if the projection of its COM lies
 * strictly inside the convex hull of actual contacts. One point in each OPEN
 * quadrant is a conservative sufficient condition. Never average contacts across
 * a doorway or use the outside bounds of a carved support as actual material.
 */
final class GravitySupport {
    private static final double EPS = 1e-7;
    private final Vec3[] points = new Vec3[4];
    private final double[] scores = new double[4];
    private final Vec3 centre, acceleration;
    private final Quat rotation;
    private final long revision;
    private final int axis, u, v;
    private final double sign;
    private double depth = -1;
    private Vec3 settled;
    private Box region;

    GravitySupport(Vec3 centre, Quat rotation, long revision, Vec3 acceleration, int axis, double sign) {
        this.centre = centre;
        this.rotation = rotation;
        this.revision = revision;
        this.acceleration = acceleration;
        this.axis = axis;
        this.sign = sign;
        u = (axis + 1) % 3;
        v = (axis + 2) % 3;
    }

    static boolean normalLanding(D6PhysicsBody body, Vec3 gravity, int axis) {
        if (body.angularMomentum().lengthSquared() != 0) return false;
        for (int i=0;i<3;i++) {
            if (i!=axis && (component(gravity,i)!=0 || component(body.linearVelocity(),i)!=0)) return false;
        }
        // Only world-aligned box faces have the same footprint as their bounds.
        return aligned(body.rotation()) && component(body.linearVelocity(),axis)*component(gravity,axis)>0;
    }

    static boolean aligned(Quat q) {
        return cardinal(q.rotate(new Vec3(1,0,0))) && cardinal(q.rotate(new Vec3(0,1,0)));
    }

    private static boolean cardinal(Vec3 basis) {
        int aligned=0;
        for (int i=0;i<3;i++) {
            double n=Math.abs(component(basis,i));
            if (Math.abs(n-1)<1e-12) aligned++;
            else if (n>1e-12) return false;
        }
        return aligned==1;
    }

    private static double component(Vec3 p,int i) {return BodyBounds.component(p,i);}
    private static double min(Box b,int i) {return i==0?b.minX:i==1?b.minY:b.minZ;}
    private static double max(Box b,int i) {return i==0?b.maxX:i==1?b.maxY:b.maxZ;}

    void contact(Box piece, Box obstacle, double penetration) {
        // After lifting the body only the deepest contacts still touch the terrain.
        if (penetration < depth) return;
        if (penetration > depth) {
            depth=penetration;
            Arrays.fill(scores,0);
        }
        double u0=Math.max(min(piece,u),min(obstacle,u)),u1=Math.min(max(piece,u),max(obstacle,u));
        double v0=Math.max(min(piece,v),min(obstacle,v)),v1=Math.min(max(piece,v),max(obstacle,v));
        if (u1-u0<=2*EPS || v1-v0<=2*EPS) return;
        // A single real patch can span the mass centre in one or both directions.
        // Sample *inside* each occupied quadrant, never on a touching edge.
        double cu=component(centre,u),cv=component(centre,v);
        double face=sign>0?max(obstacle,axis):min(obstacle,axis);
        for (int quadrant=0;quadrant<4;quadrant++) {
            double left=(quadrant&1)==0?u0:Math.max(u0,cu);
            double right=(quadrant&1)==0?Math.min(u1,cu):u1;
            double low=(quadrant&2)==0?v0:Math.max(v0,cv);
            double high=(quadrant&2)==0?Math.min(v1,cv):v1;
            if (right-left>2*EPS && high-low>2*EPS)
                sample((left+right)*.5,(low+high)*.5,face);
        }
    }

    private void sample(double a,double b,double face) {
        double du=a-component(centre,u),dv=b-component(centre,v);
        int quadrant=(du>0?1:0)|(dv>0?2:0);
        double score=Math.min(Math.abs(du),Math.abs(dv));
        if (score<=Math.max(EPS,scores[quadrant])) return;
        points[quadrant]=axis==0?new Vec3(face,a,b):axis==1?new Vec3(b,face,a):new Vec3(a,b,face);
        scores[quadrant]=score;
    }

    boolean balanced(double lift) {
        return depth==lift && scores[0]>0 && scores[1]>0 && scores[2]>0 && scores[3]>0;
    }

    void settle(Vec3 position, Box bounds) {
        settled=position;
        region=bounds;
    }

    boolean unchanged(D6PhysicsBody body,long currentRevision,Vec3 gravity) {
        if (revision!=currentRevision || !rotation.equals(body.rotation()) || !acceleration.equals(gravity)
                || body.linearVelocity().lengthSquared()!=0 || body.angularMomentum().lengthSquared()!=0
                || body.accumulatedTorque().lengthSquared()!=0
                || body.accumulatedForce().minus(gravity.scaled(body.mass())).lengthSquared()!=0) return false;
        return body.position().minus(settled).lengthSquared()<=1e-18;
    }

    boolean stillSupported(BlockBodyEntity owner) {
        if (!owner.collisionRegionAvailable(region)) return false;
        // Fresh world geometry every tick, including partial-cell edits which do not
        // change the palette state. These are four tiny probes, not a terrain cache.
        for (var p:points) {
            var probe = new Box(p.x()-1e-5,p.y()-1e-5,p.z()-1e-5,p.x()+1e-5,p.y()+1e-5,p.z()+1e-5);
            boolean found=false;
            search: for (var shape:owner.getWorld().getBlockCollisions(owner,probe)) {
                for (var obstacle:shape.getBoundingBoxes()) {
                    double face=sign>0?max(obstacle,axis):min(obstacle,axis);
                    if (Math.abs(face-component(p,axis))<=EPS
                            && min(obstacle,u)<component(p,u) && component(p,u)<max(obstacle,u)
                            && min(obstacle,v)<component(p,v) && component(p,v)<max(obstacle,v)) {
                        found=true;
                        break search;
                    }
                }
            }
            if (!found) return false;
        }
        return true;
    }
}
