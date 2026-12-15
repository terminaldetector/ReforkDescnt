package com.terminaldetector.drmd.ai;

import net.minecraft.util.math.Vec3d;

import java.util.UUID;

/** Predict one pair in the already bounded flock sample. All vectors are self minus neighbour.
 * Width and height are the sums of the two corresponding half extents. */
final class DroneSeparation {
    private DroneSeparation(){}

    static Vec3d predict(UUID self,UUID neighbour,Vec3d offset,Vec3d relative,double width,double height){
        if(width<=0||height<=0||self.equals(neighbour))return Vec3d.ZERO;
        // Measure closest approach in units of clearance. A tall drone needs
        // more room above and below, without widening its horizontal lane.
        double horizontal=1/(width*width),vertical=1/(height*height);
        double approach=(offset.x*relative.x+offset.z*relative.z)*horizontal+offset.y*relative.y*vertical;
        double speed=(relative.x*relative.x+relative.z*relative.z)*horizontal+relative.y*relative.y*vertical;
        double time=speed>1e-8?Math.clamp(-approach/speed,0,4):0;
        double dx=offset.x+relative.x*time,dy=offset.y+relative.y*time,dz=offset.z+relative.z*time;
        double gap=Math.max(Math.max(Math.abs(dx),Math.abs(dz))/width,Math.abs(dy)/height);
        if(!(gap<1.1))return Vec3d.ZERO;
        Vec3d direction;
        if(gap>.0001)direction=new Vec3d(dx,dy,dz).normalize();
        else if(time>0){
            // Head-on: pick opposite vertical lanes for horizontal traffic and
            // opposite horizontal lanes in a shaft. Reversing the pair reverses the turn.
            direction=(Math.abs(relative.x)>=Math.abs(relative.z)
                    ?new Vec3d(-relative.y,relative.x,0)
                    :new Vec3d(0,-relative.z,relative.y)).normalize();
        }else{
            var escape=OverlapSeparation.between(self,neighbour);
            direction=new Vec3d(escape.x(),escape.y(),escape.z());
        }
        return direction.multiply((1-gap/1.1)*(1-.1*time));
    }
}
