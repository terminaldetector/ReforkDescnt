package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import java.util.Optional;

/** Sparse contact volumes measured from the ankle plane, independent of the client model. */
final class TripodParts {
    private final TripodEntity actor;
    private final Vec3d up;
    private final double height;
    private final Vec3d[] joints=new Vec3d[9];
    TripodParts(TripodEntity actor) {
        this.actor=actor;
        up=TripodSupport.up(actor);
        height=actor.getHeight();
        Vec3d root=actor.getPos();
        for(int leg=0;leg<3;leg++) {
            Vec3d radial=TripodSupport.foot(actor,leg).subtract(root).normalize();
            double reach=actor.isStowed()?.14*height:actor.tripodClass().footRadius();
            double shift=actor.isStowed()?0:actor.footOffset(leg);
            joints[leg*3]=root.add(up.multiply(.57*height)).add(radial.multiply(.115*height));
            joints[leg*3+1]=root.add(up.multiply(.34*height+shift*.45)).add(radial.multiply(reach*1.04));
            joints[leg*3+2]=root.add(up.multiply(.025*height+shift)).add(radial.multiply(reach));
        }
    }
    private static Vec3d local(Vec3d p,Vec3d origin,Vec3d axis) {
        return ActorFrameMath.toLocal(p.subtract(origin),axis);
    }
    // A short oriented box for each link. Compare parametric time, never part index.
    private static double hit(Vec3d a,Vec3d b,Vec3d origin,Vec3d axis,Box box) {
        Vec3d from=local(a,origin,axis),to=local(b,origin,axis);
        if(box.contains(from))return 0;
        var p=box.raycast(from,to);
        return p.isEmpty()?Double.POSITIVE_INFINITY:from.squaredDistanceTo(p.get());
    }
    private Vec3d engineSpace(Vec3d point){
        var v=local(point,actor.getPos(),up);
        double a=Math.toRadians(actor.bodyYaw),c=Math.cos(a),s=Math.sin(a);
        return new Vec3d(c*v.x+s*v.z,v.y,c*v.z-s*v.x).multiply(1/height);
    }
    private static final Box PORT=new Box(-.41,.56,-.1,-.245,.845,.1);
    private static final Box STARBOARD=new Box(.245,.56,-.1,.41,.845,.1);
    int engineAt(Vec3d p){
        if(actor.tripodClass()!=TripodClass.FLYING||actor.isStowed())return 0;
        var v=engineSpace(p);
        if(v.y<.55999||v.y>.84501||Math.abs(v.z)>.10001||Math.abs(v.x)<.24499||Math.abs(v.x)>.41001)return 0;
        return v.x<0?-1:1;
    }
    Optional<Vec3d> trace(Vec3d start,Vec3d end) {
        double h=height;
        double best=hit(start,end,actor.getPos(),up,new Box(-.21*h,.55*h,-.21*h,.21*h,.82*h,.21*h));
        best=Math.min(best,hit(start,end,actor.getPos(),up,new Box(-.085*h,.8*h,-.085*h,.085*h,h,.085*h)));
        for(int i=0;i<3;i++)for(int j=0;j<2;j++){
            Vec3d from=joints[i*3+j],delta=joints[i*3+j+1].subtract(from);
            double r=(j==0?.036:.029)*h;
            best=Math.min(best,hit(start,end,from,delta.normalize(),new Box(-r,-r,-r,r,delta.length()+r,r)));
        }
        if(actor.tripodClass()==TripodClass.FLYING&&!actor.isStowed()){
            var a=engineSpace(start);var b=engineSpace(end);
            double t=Math.min(hit(a,b,Vec3d.ZERO,ActorFrameMath.WORLD_UP,PORT),
                hit(a,b,Vec3d.ZERO,ActorFrameMath.WORLD_UP,STARBOARD));
            best=Math.min(best,t*h*h);
        }
        if(!Double.isFinite(best))return Optional.empty();
        return Optional.of(start.add(end.subtract(start).normalize().multiply(Math.sqrt(best))));
    }
    int legAt(Vec3d impact) {
        if(impact.subtract(actor.getPos()).dotProduct(up)>.55*height)return -1;
        double nearest=.065*.065*height*height;
        int result=-1;
        for(int i=0;i<3;i++)for(int j=0;j<2;j++){
            Vec3d from=joints[i*3+j],delta=joints[i*3+j+1].subtract(from);
            double t=Math.clamp(impact.subtract(from).dotProduct(delta)/delta.lengthSquared(),0,1);
            double d=from.add(delta.multiply(t)).squaredDistanceTo(impact);
            if(d<nearest){nearest=d;result=i;}
        }
        return result;
    }
}
