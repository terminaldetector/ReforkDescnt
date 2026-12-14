package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.entity.DroneEntity;
import net.minecraft.entity.Entity;
import com.terminaldetector.drmd.hyrender.core.GeometryChanges;
import com.terminaldetector.drmd.world.geometry.TerrainChanges;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.*;

/** Reactive route recovery for a physically blocked drone; unobstructed flight performs no geometry search. */
public final class DroneNavigation {
    private static final boolean TRACE=Boolean.getBoolean("drmd.debugDroneNavigation");
    private static final Map<World,RouteWorkBudget> BUDGETS=new WeakHashMap<>();
    private final DroneEntity drone;
    private final Entity actor;
    private Vec3d previous,issued=Vec3d.ZERO,destination;
    private int stalled,index;
    private long retryAt,expires,visibilityAt;
    private Vec3d visibilityTarget,visibilityOrigin;
    private boolean blockedSight,sightRoute;
    private BoundedFlightPath search;
    private FlightRouteSpace space;
    private List<BoundedFlightPath.Cell> route=List.of();
    private long portalFrame;
    private ServerWorld observedWorld;
    private GeometryChanges.Cursor sightChanges, pathChanges;
    private Vec3d pathOrigin;
    private long nextReplan;
    public DroneNavigation(DroneEntity drone){this((Entity)drone);}
    public DroneNavigation(Entity actor){
        this.actor=actor;
        drone=actor instanceof DroneEntity member?member:null;
        portalFrame=drone==null?0:drone.portalFrameRevision();
    }
    static RouteWorkBudget workBudget(World world){return BUDGETS.computeIfAbsent(world,w->new RouteWorkBudget(16,48,8));}
    private RouteWorkBudget budget(){return workBudget(actor.getWorld());}
    static void portalDeparted(DroneEntity drone){var budget=BUDGETS.get(drone.getWorld());if(budget!=null)budget.release(drone.getUuid());}
    private void currentFrame(){
        if (actor.getWorld() instanceof ServerWorld server && server != observedWorld) {
            if (observedWorld != null) {
                var old = BUDGETS.get(observedWorld);
                if (old != null) old.release(actor.getUuid());
                stop();
                blockedSight = false;
                retryAt = 0;
            }
            observedWorld = server;
            pathOrigin = null;
            nextReplan = 0;
            sightChanges = TerrainChanges.subscribe(server);
            pathChanges = TerrainChanges.subscribe(server);
        }
        if(drone==null){
            if(previous==null||previous.squaredDistanceTo(actor.getBoundingBox().getCenter())<=64)return;
        }else if(portalFrame==drone.portalFrameRevision())return;
        stop();pathOrigin=null;nextReplan=0;destination=null;visibilityOrigin=null;visibilityAt=0;blockedSight=false;retryAt=actor.getWorld().getTime();expires=0;index=0;portalFrame=drone==null?0:drone.portalFrameRevision();
    }
    public void stop(){budget().release(actor.getUuid());search=null;space=null;route=List.of();pathOrigin=null;previous=null;issued=Vec3d.ZERO;stalled=0;visibilityTarget=null;sightRoute=false;}
    private static boolean changed(GeometryChanges.Cursor cursor, Vec3d a, Vec3d b, int margin) {
        if (cursor == null || a == null || b == null) return false;
        if (!(a.lengthSquared()+b.lengthSquared() < 1e17)) return true;
        return cursor.poll(MathHelper.floor(Math.min(a.x,b.x))-margin, MathHelper.floor(Math.min(a.y,b.y))-margin,
                MathHelper.floor(Math.min(a.z,b.z))-margin, MathHelper.floor(Math.max(a.x,b.x))+margin,
                MathHelper.floor(Math.max(a.y,b.y))+margin, MathHelper.floor(Math.max(a.z,b.z))+margin);
    }

    public boolean occluded(Vec3d target){
        currentFrame();
        long tick=actor.getWorld().getTime();var origin=actor.getBoundingBox().getCenter();
        if(visibilityTarget==null||tick<visibilityAt-4||tick>=visibilityAt||target.squaredDistanceTo(visibilityTarget)>4||origin.squaredDistanceTo(visibilityOrigin)>4
                ||changed(sightChanges,visibilityOrigin,visibilityTarget,1)){
            if(sightChanges!=null)sightChanges.reset();
            blockedSight=FlightRouteSpace.occluded(actor,target);visibilityAt=tick+4;visibilityTarget=target;visibilityOrigin=origin;
        }
        return blockedSight;
    }
    boolean hasRouteWork() { return search != null || !route.isEmpty(); }
    Vec3d steer(Vec3d velocity,Vec3d target){return steer(velocity,target,false);}
    Vec3d steer(Vec3d velocity,Vec3d target,boolean seekSight) {
        return steer(velocity,target,seekSight,false);
    }
    Vec3d investigate(Vec3d velocity,Vec3d target){return steer(velocity,target,true,true);}
    private Vec3d steer(Vec3d velocity,Vec3d target,boolean seekSight,boolean investigation) {
        return steer(velocity,target,seekSight,investigation,drone!=null&&drone.ufoEscort()!=null);
    }
    /** Scanner and Seeker retain their weapon-specific manoeuvres in open space. */
    public Vec3d steerFlyer(Vec3d velocity,Vec3d target,boolean trackingEnemy) {
        boolean obstructed=trackingEnemy&&occluded(target);
        return steer(velocity,target,obstructed,false,true);
    }
    /** Quiet repair must not rely on vanilla terrain stalls to notice a moving-grid wall. */
    Vec3d quietSupport(Vec3d velocity,Vec3d target){return steer(velocity,target,false,false,true);}
    private Vec3d steer(Vec3d velocity,Vec3d target,boolean seekSight,boolean investigation,boolean guardMaterial) {
        if(actor.getWorld().isClient)return velocity;
        currentFrame();
        var centre=actor.getBoundingBox().getCenter();long tick=actor.getWorld().getTime();
        // A changed passage also wakes a failed search during its cooldown. Bound
        // restarts while a drill is running. Actual movement is swept every step.
        if (pathOrigin != null && tick >= nextReplan && changed(pathChanges,pathOrigin,destination,
                2 + MathHelper.ceil(Math.max(actor.getWidth(),actor.getHeight())*.5))) {
            cancel(tick,0);
            nextReplan = tick + 12;
            pathOrigin = null;
        }
        if(sightRoute&&!seekSight)cancel(tick,0);
        if(previous!=null&&issued.lengthSquared()>1e-5) {
            double progress=centre.subtract(previous).dotProduct(issued.normalize());
            stalled=progress<issued.length()*.5?stalled+1:0;
        }
        if((search!=null||!route.isEmpty())&&(tick>expires||destination.squaredDistanceTo(target)>64))cancel(tick,2);
        boolean directBlocked=guardMaterial&&!FlightRouteSpace.clearMovement(actor,velocity);
        if(directBlocked)stalled=Math.max(stalled,3);
        Vec3d result=directBlocked?Vec3d.ZERO:velocity;
        Vec3d separation=drone==null?Vec3d.ZERO:DroneSwarmAi.closeSeparation(drone);
        if(!route.isEmpty()) {
            while(index<route.size()&&space.point(route.get(index)).squaredDistanceTo(centre)<.0004)index++;
            if(index>=route.size())cancel(tick,20);
            else {
                // Smooth short turns for solo flyers too. Revalidate against current moving hulls.
                int next=waypoint(route,index,cell->space.clearActual(space.point(cell).subtract(centre)));
                if(next<0){trace("blocked waypoint");cancel(tick,4);result=Vec3d.ZERO;}
                else {
                    index=next;
                    var delta=space.point(route.get(index)).subtract(centre);
                    result=delta.normalize().multiply(Math.min(velocity.length(),delta.length()*.4));
                }
            }
        }
        if(search!=null) {
            if(!budget().begin(actor.getUuid(),tick)){cancel(tick,4);var fallback=directBlocked?Vec3d.ZERO:velocity;previous=centre;issued=fallback;return fallback;}
            search.step(budget().take(actor.getUuid(),tick));
            if(search.status()==BoundedFlightPath.Status.FOUND) {
                route=search.path();trace("found "+route);index=0;search=null;budget().release(actor.getUuid());
            }else if(search.status()!=BoundedFlightPath.Status.SEARCHING){trace("search ended "+search.status()+" visited="+search.visitedCells());cancel(tick,40);}
            result=Vec3d.ZERO;
        }else if(route.isEmpty()&&(stalled>=3||seekSight)&&tick>=retryAt&&target.squaredDistanceTo(centre)>1) {
            if(budget().begin(actor.getUuid(),tick)) {
                destination=target;sightRoute=seekSight;space=new FlightRouteSpace(actor);
                pathOrigin=centre;
                if(pathChanges!=null)pathChanges.reset();
                var anchor=space.point(new BoundedFlightPath.Cell(0,0,0));
                if(!space.clearActual(anchor.subtract(centre))){cancel(tick,20);var fallback=directBlocked?Vec3d.ZERO:velocity;previous=centre;issued=fallback;return fallback;}
                var delta=target.subtract(anchor);if(delta.length()>24)delta=delta.normalize().multiply(24);
                expires=tick+200;
                var goal=new BoundedFlightPath.Cell((int)Math.round(delta.x),(int)Math.round(delta.y),(int)Math.round(delta.z));
                // Large flyers cannot always occupy a target's exact cell, e.g. below a low roof.
                // This only chooses a waypoint. The live goal still verifies sight before acting.
                var local=space;
                search=new BoundedFlightPath(new BoundedFlightPath.Cell(0,0,0),goal,32,512,space,seekSight?2:1,
                        seekSight&&!investigation ? cell->FlightRouteSpace.clearSight(actor,local.point(cell),target,4) : null);
                trace("begin goal="+goal);result=Vec3d.ZERO;
            }else retryAt=tick+2+(actor.getUuid().getLeastSignificantBits()&3);
        }
        if(search==null&&separation.lengthSquared()>1e-8&&velocity.lengthSquared()>1e-8){
            double speed=velocity.length();var adjusted=result.add(separation.multiply(Math.min(.12,speed*.4)));
            if(adjusted.lengthSquared()>speed*speed)adjusted=adjusted.normalize().multiply(speed);
            if(FlightRouteSpace.clearMovement(actor,adjusted))result=adjusted;
            else{var escape=separation.multiply(Math.min(.12,speed*.4));if(FlightRouteSpace.clearMovement(actor,escape))result=escape;}
        }
        // The unmodified velocity already passed the full sweep above. Only probe a changed
        // command again, so open-space Scanner and Seeker flight needs one sweep per update.
        if(guardMaterial&&result!=velocity&&result!=Vec3d.ZERO&&!FlightRouteSpace.clearMovement(actor,result))result=Vec3d.ZERO;
        previous=centre;issued=result;return result;
    }
    /** Three sweeps at most. A blocked longer segment may still have a safe prefix. */
    static int waypoint(List<BoundedFlightPath.Cell> route,int index,
                        java.util.function.Predicate<BoundedFlightPath.Cell> clear){
        for(int i=Math.min(route.size()-1,index+2);i>=index;i--)if(clear.test(route.get(i)))return i;
        return -1;
    }
    private void trace(String message){if(TRACE)com.terminaldetector.drmd.DescentMod.LOGGER.info("[drmd route] {} role={} pos={} stalled={}",message,drone==null?actor.getType():drone.getRole().id,actor.getPos(),stalled);}
    private void cancel(long tick,int delay){trace("cancel delay="+delay);budget().release(actor.getUuid());search=null;route=List.of();space=null;sightRoute=false;retryAt=tick+delay;}
}
