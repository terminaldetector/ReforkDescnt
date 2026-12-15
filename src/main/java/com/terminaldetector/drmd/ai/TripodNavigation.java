package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.ai.BoundedFlightPath.Cell;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Local bypass for a large flyer. The normal thrust controller still owns acceleration and landing. */
public final class TripodNavigation {
    private static final Map<World,RouteWorkBudget> BUDGETS=new WeakHashMap<>();
    private static final double STEP=3.5;
    private static final Cell START=new Cell(0,0,0);
    private RouteWorkBudget budget;
    private UUID pilot, target;
    private Entity attached;
    private boolean holding;
    private Vec3d origin, axis, aim;
    private World world;
    private BoundedFlightPath search;
    private List<Cell> path=List.of();
    private int index;
    private long deadline, probeAt, progressBy;
    private double bestDistance;
    private int lastProbe;

    static Vec3d offset(Cell cell){return new Vec3d(cell.x()*STEP,cell.y()*STEP,cell.z()*STEP);}

    static BoundedFlightPath bypass(Vec3d heading,BoundedFlightPath.Space clearance){
        return bypass(heading,null,clearance);
    }

    // A high shelf may continue past the projected goal. Accept a high (or low)
    // exit after advancing at least one hull length in the direction of travel.
    static BoundedFlightPath bypass(Vec3d heading,Box hull,BoundedFlightPath.Space clearance){
        var dir=heading.normalize();
        double span=hull==null?0:Math.abs(dir.x)*hull.getLengthX()
                +Math.abs(dir.y)*hull.getLengthY()+Math.abs(dir.z)*hull.getLengthZ();
        int advance=Math.clamp((int)Math.ceil((span+STEP)/STEP),6,12);
        int steps=advance+1,radius=steps+2;
        var end=new Cell((int)Math.round(dir.x*steps),(int)Math.round(dir.y*steps),(int)Math.round(dir.z*steps));
        return new BoundedFlightPath(START,end,radius,320,clearance,3,3*radius,
                cell->offset(cell).dotProduct(dir)>=advance*STEP);
    }

    private void release(){
        if(budget!=null)budget.release(pilot);
        budget=null;search=null;
    }
    public void stop(){
        release();
        path=List.of();world=null;target=null;pilot=null;attached=null;probeAt=0;holding=false;
    }

    private Vec3d retry(long now,int delay){
        stop();
        holding=true;probeAt=now+delay;
        return Vec3d.ZERO;
    }
    /** Skip assembly geometry work between successful open-space probes. */
    public boolean coasting(long now){return world==null&&!holding&&now<probeAt;}

    public Vec3d steer(Entity actor,Entity enemy,Vec3d up,Vec3d desired,double authority){
        return steer(actor,enemy,up,desired,.32*authority,actor.getBoundingBox().getCenter(),null);
    }

    // Keep the stowed load separate, so a narrow obstruction below a wing
    // cannot block the ship and a Colossus cannot inflate the hull probe.
    private record Carrier(Box hull,Box payload,Entity module){
        boolean clear(Entity actor,Vec3d start,Vec3d move){
            return FlightRouteSpace.clearCarrier(actor,module,hull.offset(start),move)
                    &&(payload==null||FlightRouteSpace.clearCarrier(actor,module,payload.offset(start),move));
        }
        Box bounds(){return payload==null?hull:hull.union(payload);}
    }

    /** Mass centre and occupied volume are different when a ship carries cargo.
     * All steering velocities here are world blocks per tick. */
    public Vec3d steerCarrier(Entity actor,Entity enemy,Vec3d desired,Vec3d centre,Box hull,Box payload,Entity module){
        return steer(actor,enemy,new Vec3d(0,1,0),desired,.15,centre,new Carrier(hull,payload,module));
    }

    private static boolean clear(Entity actor,Carrier assembly,Vec3d displacement){
        return assembly==null?FlightRouteSpace.clearMovement(actor,displacement)
                :assembly.clear(actor,Vec3d.ZERO,displacement);
    }

    /** Once every four ticks in open flight. At most three search expansions per world tick
     * shared by the flying tripods and carriers. No chunk tickets or asynchronous world reads. */
    private Vec3d steer(Entity actor,Entity enemy,Vec3d up,Vec3d desired,double speed,Vec3d centre,Carrier assembly){
        var level=actor.getWorld();
        long now=level.getTime();
        var objective=enemy==null?actor.getUuid():enemy.getUuid();
        boolean carrier=assembly!=null;
        var module=carrier?assembly.module():null;
        if(world!=null&&(world!=level||now>=deadline||!objective.equals(target)||attached!=module
                ||axis.dotProduct(up)<.995||enemy!=null&&enemy.getPos().squaredDistanceTo(aim)>12*12
                ||search!=null&&centre.squaredDistanceTo(origin)>9))stop();
        if(world==null){
            if(now<probeAt)return holding?Vec3d.ZERO:desired;
            if(desired.lengthSquared()<1e-5)return desired;
            holding=false;probeAt=now+4;
            // A capital ship needs more braking distance per unit speed than a flyer.
            var look=desired.normalize().multiply(Math.min(STEP,desired.length()*(carrier?18:7)));
            if(clear(actor,assembly,look))return desired;
            var pool=BUDGETS.computeIfAbsent(level,k->new RouteWorkBudget(6,3,2,2));
            if(!pool.begin(actor.getUuid(),now))return retry(now,4);
            budget=pool;pilot=actor.getUuid();world=level;
            target=objective;aim=enemy==null?null:enemy.getPos();axis=up;origin=centre;attached=module;
            deadline=now+(carrier?180:100);
            // Freeze the starting volume for the search, then recheck every
            // bend with the live rotation, attachments and inertial position.
            search=bypass(desired,carrier?assembly.bounds():actor.getBoundingBox(),(a,b)->{
                var start=offset(a);
                var travel=offset(b).subtract(start);
                return carrier?assembly.clear(actor,start,travel)
                        :FlightRouteSpace.clearAxisEdge(actor,origin.add(start),travel);
            });
        }
        if(search!=null){
            if(!budget.begin(pilot,now))return retry(now,4);
            search.step(budget.take(pilot,now));
            if(search.status()==BoundedFlightPath.Status.SEARCHING)return Vec3d.ZERO;
            if(search.status()!=BoundedFlightPath.Status.FOUND)return retry(now,20);
            path=search.path();release();
            index=1;lastProbe=-1;deadline=now+(carrier?800:240);
        }
        while(index<path.size()){
            var delta=origin.add(offset(path.get(index))).subtract(centre);
            double distance=delta.length();
            if(distance<.2){index++;continue;}
            if(distance>6)return retry(now,1);
            if(index!=lastProbe||distance<bestDistance-.1){
                bestDistance=distance;progressBy=now+(carrier?40:20);
            }else if(now>=progressBy)return retry(now,3);
            if(index!=lastProbe||now>=probeAt){
                var segment=distance>STEP?delta.multiply(STEP/distance):delta;
                if(!clear(actor,assembly,segment))return retry(now,3);
                lastProbe=index;probeAt=now+4;
            }
            return delta.multiply(Math.min(speed/distance,carrier?.1:.5));
        }
        stop();return desired;
    }

    /** A walker follows one flank for several strides, then tests forward again.
     * A failed flank tries its opposite; never flip every tick against a broad wall. */
    public static final class Flank {
        private int side,remaining,attempts;
        private Vec3d approach;
        public void reset(){side=remaining=attempts=0;approach=null;}
        public Vec3d candidate(Vec3d forward,Vec3d up,boolean blocked,int id){
            // Lock the original obstacle normal. Re-aiming at a moving target on
            // every step would turn the chassis straight back into the same wall.
            if(side==0||approach==null||Math.abs(approach.dotProduct(up))>.05)approach=forward;
            if(blocked&&side==0)reject(id);
            return side==0?forward:up.crossProduct(approach).normalize().multiply(side);
        }
        public void accept(){
            attempts=0;
            if(side!=0&&--remaining<=0)side=0;
        }
        public void reject(int id){
            if(++attempts>2){reset();return;}
            side=side==0?((id&1)==0?1:-1):-side;
            remaining=5;
        }
    }
}
