package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;
import java.util.UUID;

/**
 * One moving foot, two bearing legs, or a short limp after a lost socket.
 * A planted toe lives in world coordinates or the deck's own frame. The foot
 * may lose its support even during a stride.
 * Anchors are transient contacts, reacquired after loading or a frame change.
 */
final class TripodGait {
    private record Anchor(UUID deck,long epoch,Vec3d point) {
        static Anchor at(Vec3d contact,BlockBodyEntity deck){
            return deck==null?new Anchor(null,0,contact):
                new Anchor(deck.getUuid(),deck.portalEpoch(),deck.worldToLocal(contact));
        }
        Vec3d resolve(TripodEntity actor){
            if(deck==null)return point;
            var body=BodySpatialIndex.find(actor.getWorld(),deck).orElse(null);
            return body==null||!body.isAlive()||body.portalEpoch()!=epoch?null:body.localToWorld(point);
        }
    }

    private final Anchor[] lock=new Anchor[3];
    private final Vec3d[] sampleAt=new Vec3d[3], neutral=new Vec3d[3];
    private Vec3d previousUp;
    private Anchor landing;
    private int moving=-1,elapsed,duration,last;
    private double startHeight,endHeight,arc;
    private boolean landed,braking;
    private float rise;

    void reset(){
        Arrays.fill(lock,null);
        previousUp=null;moving=-1;landing=null;rise=0;landed=false;braking=false;
    }
    boolean inStep(){return moving>=0;}
    boolean inStep(int i){return moving==i;}
    double offset(int i){return i==moving?rise:0;}
    int last(){return last;}
    Vec3d point(int i){return sampleAt[i];}
    boolean landed(){return landed;}
    boolean braking(){return braking;}

    private static Vec3d plane(Vec3d p,Vec3d origin,Vec3d up){
        return p.subtract(up.multiply(p.subtract(origin).dotProduct(up)));
    }

    TripodSupport.Sample advance(TripodEntity actor,Vec3d up){
        var type=actor.tripodClass();
        var origin=actor.getPos();
        double radius=type.footRadius();
        // A frame discontinuity cannot drag a locked toe into a different room.
        if(previousUp!=null&&up.dotProduct(previousUp)<.94||actor.hasNoGravity()||actor.isStowed())reset();
        previousUp=up;landed=false;braking=false;rise=0;
        int available=7;
        for(int i=0;i<3;i++)if(actor.legDamage(i)>=1)available&=~(1<<i);
        int usable=Integer.bitCount(available);
        double threshold=Math.min(.23*radius,type.speed*6)*(usable==2?.65:1);
        double worst=threshold*threshold;
        int next=-1;
        int fixed=0;
        for(int n=1;n<=3;n++){
            int i=(last+n)%3;
            var desired=neutral[i]=TripodSupport.foot(actor,i);
            var anchor=lock[i]==null?null:lock[i].resolve(actor);
            if(anchor==null||anchor.squaredDistanceTo(desired)>radius*radius*.65||(available&1<<i)==0){
                lock[i]=null;sampleAt[i]=desired;
                if(i==moving){moving=-1;landing=null;}
                continue;
            }
            fixed++;
            var planted=sampleAt[i]=plane(anchor,origin,up);
            double error=planted.squaredDistanceTo(desired);
            if(error>worst){next=i;worst=error;}
        }
        // Land the foot slightly ahead of the neutral stance, never outside reach.
        if(moving<0&&usable>=2&&fixed==usable&&next>=0&&actor.supportMask()==available){
            var old=sampleAt[next];
            Vec3d delta=neutral[next].subtract(old);
            var goal=neutral[next].add(delta.normalize().multiply(Math.min(threshold,delta.length()*.75)));
            // A desired position receives a fresh probe before we give up the old foothold.
            var trial=TripodSupport.prospect(actor,goal,up);
            if(trial.normal().lengthSquared()>.5){
                moving=next;elapsed=0;
                duration=switch(type){case LIGHT -> 4;case MEDIUM,FLYING -> 6;case HEAVY -> 9;case COLOSSUS -> 12;};
                // Shorten the cycle when lateral travel or turning is using up
                // reach faster than the class's normal cadence.
                var v=actor.getVelocity();
                double speed=v.subtract(up.multiply(v.dotProduct(up))).length();
                if(speed>.001)duration=Math.min(duration,Math.max(2,(int)(radius*.26/speed)));
                // Do not start a limp over a missing floor. Only an actually
                // disabled third socket permits a briefer single-foot phase.
                if(usable==2)duration=Math.min(4,duration);
                startHeight=actor.footOffset(next);
                endHeight=trial.offset();
                arc=Math.min(type.step,actor.getHeight()*.058)+Math.abs(endHeight-startHeight)*.35;
                landing=Anchor.at(goal.add(up.multiply(endHeight)),trial.support());
            }else braking=true;
        }
        if(moving>=0){
            var goal=landing.resolve(actor);
            if(goal==null||usable<2||fixed<usable||goal.squaredDistanceTo(neutral[moving])>radius*radius*.85){
                lock[moving]=null;sampleAt[moving]=neutral[moving];moving=-1;landing=null;
            } else {
                double t=++elapsed/(double)duration;
                double s=t*t*(3-2*t);
                var flat=plane(goal,origin,up);
                sampleAt[moving]=sampleAt[moving].lerp(flat,s);
                rise=(float)(startHeight+(endHeight-startHeight)*s+4*t*(1-t)*arc);
            }
        }
        var sample=TripodSupport.sample(actor,sampleAt);
        if(!sample.known()){reset();return sample;}
        for(int i=0;i<3;i++){
            boolean bearing=(sample.mask()&1<<i)!=0;
            if(i==moving){
                if(elapsed<duration){
                    if(bearing)rise=Math.max(rise,sample.offset(i));
                    continue;
                }
                last=i;landed=bearing;moving=-1;landing=null;
            }
            if(bearing){
                var body=sample.leg(i).support();
                // Refresh the anchor when crossing between a deck and terrain.
                if(lock[i]==null||i==last&&landed||!java.util.Objects.equals(lock[i].deck(),body==null?null:body.getUuid()))
                    lock[i]=Anchor.at(sampleAt[i].add(up.multiply(sample.offset(i))),body);
            } else lock[i]=null;
        }
        return sample;
    }
}
