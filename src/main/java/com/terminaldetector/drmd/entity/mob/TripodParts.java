package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import java.util.Optional;

/** Sparse, articulated contact volumes. The model and these volumes use the same
 * joint solution. Cast distances are always compared in squared world blocks. */
final class TripodParts {
    private final TripodEntity actor;
    private final Vec3d up;
    private final double height,width,c,s;
    private final Vec3d[] joints=new Vec3d[9];
    TripodParts(TripodEntity actor) {
        this.actor=actor;
        up=TripodSupport.up(actor);
        height=actor.getHeight();width=height*(actor.isStowed()?.64/.55:1);
        double yaw=Math.toRadians(actor.bodyYaw);
        c=Math.cos(yaw);s=Math.sin(yaw);
        for(int i=0;i<3;i++){
            if(actor.legDetached(i))continue;
            var pose=TripodPose.solve(actor,i,1);
            joints[i*3]=world(pose.hip());
            joints[i*3+1]=world(pose.knee());
            joints[i*3+2]=world(pose.ankle());
        }
    }
    private Vec3d world(Vec3d local){
        var offset=new Vec3d((c*local.x+s*local.z)*width,local.y*height,
            (s*local.x-c*local.z)*width).multiply(.01);
        return actor.getPos().add(ActorFrameMath.toWorld(offset,up));
    }
    private static Vec3d local(Vec3d p,Vec3d origin,Vec3d axis) {
        return ActorFrameMath.toLocal(p.subtract(origin),axis);
    }
    private static double hit(Vec3d a,Vec3d b,Vec3d origin,Vec3d axis,Box box) {
        Vec3d from=local(a,origin,axis),to=local(b,origin,axis);
        if(box.contains(from))return 0;
        var p=box.raycast(from,to);
        return p.isEmpty()?Double.POSITIVE_INFINITY:from.squaredDistanceTo(p.get());
    }
    private Vec3d shell(Vec3d point){
        var v=local(point,actor.getPos(),up);
        // Undo ModelPart's Z roll then X pitch around the sprung carriage.
        var delta=new Vec3d((c*v.x+s*v.z)/width,.69+.01*actor.heave(1)-v.y/height,
            (s*v.x-c*v.z)/width);
        delta=delta.rotateZ(actor.tiltZ()).rotateX(-actor.tiltX());
        return new Vec3d(delta.x,.69-delta.y,delta.z);
    }
    private static final Box CORE=new Box(-.145,.58,-.115,.145,.845,.12);
    private static final Box MAST=new Box(-.065,.805,-.195,.065,1.015,.045);
    private static final Box[] STARBOARD={
        new Box(.118,.68,-.04,.213,.796,.132),
        new Box(.14,.645,-.142,.231,.805,.102),
        new Box(.17,.59,-.05,.271,.88,.062),
        new Box(.139,.65,-.143,.289,.845,.116),
        new Box(.245,.56,-.1,.41,.845,.1)
    };
    private Box sideBox(){
        return STARBOARD[actor.tripodClass().ordinal()];
    }
    private static Vec3d mirror(Vec3d v){return new Vec3d(-v.x,v.y,v.z);}
    private boolean attached(int side){
        return actor.tripodClass()==TripodClass.FLYING||actor.moduleWear(side)<1;
    }
    private Vec3d fromShell(Vec3d p){
        var local=new Vec3d(p.x,.69-p.y,p.z).rotateX(actor.tiltX()).rotateZ(-actor.tiltZ());
        return world(new Vec3d(local.x,.69+.01*actor.heave(1)-local.y,local.z).multiply(100));
    }
    Vec3d sideCentre(int side){
        var centre=sideBox().getCenter();
        return fromShell(side<0?mirror(centre):centre);
    }
    Vec3d nearestSide(int side,Vec3d origin){
        var box=sideBox();var v=shell(origin);
        return fromShell(new Vec3d(side*Math.clamp(side*v.x,box.minX,box.maxX),
                Math.clamp(v.y,box.minY,box.maxY),Math.clamp(v.z,box.minZ,box.maxZ)));
    }
    int sideAt(Vec3d p){
        var v=shell(p);
        int side=v.x<0?-1:1;
        return attached(side)&&sideBox().expand(.00001).contains(side<0?mirror(v):v)?side:0;
    }
    boolean sensorAt(Vec3d p){return MAST.expand(.00001).contains(shell(p));}
    // Use a dimensionless ray fraction here. In stowage the two scale factors differ.
    private static double fraction(Vec3d a,Vec3d b,Box shape){
        if(shape.contains(a))return 0;
        var crossing=shape.raycast(a,b);
        return crossing.isEmpty()?Double.POSITIVE_INFINITY:a.squaredDistanceTo(crossing.get())/a.squaredDistanceTo(b);
    }
    Optional<Vec3d> trace(Vec3d start,Vec3d end) {
        if(start.squaredDistanceTo(end)<1e-16)return Optional.empty();
        var a=shell(start);var b=shell(end);
        double t=Math.min(fraction(a,b,CORE),fraction(a,b,MAST));
        var kit=sideBox();
        if(attached(1))t=Math.min(t,fraction(a,b,kit));
        if(attached(-1))t=Math.min(t,fraction(mirror(a),mirror(b),kit));
        double best=t*start.squaredDistanceTo(end);
        for(int i=0;i<3;i++){
            if(actor.legDetached(i))continue;
            for(int j=0;j<2;j++){
                Vec3d from=joints[i*3+j],delta=joints[i*3+j+1].subtract(from);
                double r=(j==0?.032:.025)*height;
                best=Math.min(best,hit(start,end,from,delta.normalize(),new Box(-r,-r,-r,r,delta.length()+r,r)));
            }
            var axis=(actor.supportMask()&1<<i)!=0?actor.supportNormal(i):up;
            double pad=.048*width;
            best=Math.min(best,hit(start,end,joints[i*3+2],axis,
                new Box(-pad,-.03*height,-pad,pad,.02*height,pad)));
        }
        if(!Double.isFinite(best))return Optional.empty();
        return Optional.of(start.add(end.subtract(start).normalize().multiply(Math.sqrt(best))));
    }
    int legAt(Vec3d impact) {
        double nearest=.08*.08*height*height;
        int result=-1;
        for(int i=0;i<3;i++)if(!actor.legDetached(i))for(int j=0;j<2;j++){
            Vec3d from=joints[i*3+j],delta=joints[i*3+j+1].subtract(from);
            double t=Math.clamp(impact.subtract(from).dotProduct(delta)/delta.lengthSquared(),0,1);
            double d=from.add(delta.multiply(t)).squaredDistanceTo(impact);
            if(d<nearest){nearest=d;result=i;}
        }
        return result;
    }
}
