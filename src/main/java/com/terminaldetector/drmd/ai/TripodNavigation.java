package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.ai.BoundedFlightPath.Cell;
import net.minecraft.entity.Entity;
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
    private Vec3d origin, axis, aim;
    private World world;
    private BoundedFlightPath search;
    private List<Cell> path=List.of();
    private int index;
    private long deadline, probeAt, progressBy;
    private double bestDistance;
    private int lastProbe;

    static Vec3d offset(Cell cell){return new Vec3d(cell.x()*STEP,cell.y()*STEP,cell.z()*STEP);}

    // Aim beyond the near wall and the entire nacelle, then return control to the orbit.
    // The bypass may end early only after clearing the obstacle along the requested axis.
    static BoundedFlightPath bypass(Vec3d heading,BoundedFlightPath.Space clearance){
        var dir=heading.normalize();
        var end=new Cell((int)Math.round(dir.x*7),(int)Math.round(dir.y*7),(int)Math.round(dir.z*7));
        return new BoundedFlightPath(START,end,9,320,clearance,3,
                cell->offset(cell).dotProduct(dir)>=6*STEP);
    }

    private void release(){
        if(budget!=null)budget.release(pilot);
        budget=null;search=null;
    }
    public void stop(){
        release();
        path=List.of();world=null;target=null;pilot=null;probeAt=0;
    }

    /** Once every four ticks in open flight. At most three search expansions per world tick,
     * including all flying tripod variants. No chunk tickets or asynchronous world reads. */
    public Vec3d steer(Entity actor,Entity enemy,Vec3d up,Vec3d desired,double authority){
        var level=actor.getWorld();
        long now=level.getTime();
        var centre=actor.getBoundingBox().getCenter();
        if(world!=null&&(world!=level||now>=deadline||!enemy.getUuid().equals(target)
                ||axis.dotProduct(up)<.995||enemy.getPos().squaredDistanceTo(aim)>12*12
                ||search!=null&&centre.squaredDistanceTo(origin)>9))stop();
        if(world==null){
            if(now<probeAt||desired.lengthSquared()<1e-5)return desired;
            probeAt=now+4;
            var look=desired.normalize().multiply(Math.min(STEP,desired.length()*7));
            if(FlightRouteSpace.clearMovement(actor,look))return desired;
            var pool=BUDGETS.computeIfAbsent(level,k->new RouteWorkBudget(6,3,2,2));
            if(!pool.begin(actor.getUuid(),now))return desired;
            budget=pool;pilot=actor.getUuid();world=level;
            target=enemy.getUuid();aim=enemy.getPos();axis=up;origin=centre;
            deadline=now+100;
            search=bypass(desired,(a,b)->FlightRouteSpace.clearAxisEdge(actor,
                    origin.add(offset(a)),offset(b).subtract(offset(a))));
        }
        if(search!=null){
            if(!budget.begin(pilot,now)){stop();return desired;}
            search.step(budget.take(pilot,now));
            if(search.status()==BoundedFlightPath.Status.SEARCHING)return Vec3d.ZERO;
            if(search.status()!=BoundedFlightPath.Status.FOUND){
                stop();probeAt=now+20;return desired;
            }
            path=search.path();release();
            index=1;lastProbe=-1;deadline=now+240;
        }
        while(index<path.size()){
            var delta=origin.add(offset(path.get(index))).subtract(centre);
            double distance=delta.length();
            if(distance<.2){index++;continue;}
            // Revalidate each bend from the actual (inertial) position, including moving hulls.
            // Vanilla + ActorFrames still test the final, accelerated movement every tick.
            if(distance>6){stop();return desired;}
            // An actor or a newly closed hatch can pin the hull even on a clear
            // terrain edge. Give up this waypoint instead of hovering until expiry.
            if(index!=lastProbe||distance<bestDistance-.1){
                bestDistance=distance;progressBy=now+20;
            }else if(now>=progressBy){
                stop();probeAt=now+3;return desired;
            }
            if(index!=lastProbe||now>=probeAt){
                var segment=distance>STEP?delta.multiply(STEP/distance):delta;
                if(!FlightRouteSpace.clearMovement(actor,segment)){
                    stop();probeAt=now+3;return Vec3d.ZERO;
                }
                lastProbe=index;probeAt=now+4;
            }
            return delta.multiply(Math.min(.32*authority/distance,.5));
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
