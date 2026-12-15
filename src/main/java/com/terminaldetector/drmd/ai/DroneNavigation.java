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
    private Vec3d visibilityTarget,visibilityOrigin,visibilitySample;
    private boolean blockedSight,sightRoute;
    private BoundedFlightPath search;
    private FlightRouteSpace space;
    private List<BoundedFlightPath.Cell> route=List.of();
    private long portalFrame;
    private ServerWorld observedWorld;
    private GeometryChanges.Cursor sightChanges, pathChanges;
    private Vec3d pathOrigin;
    private long nextReplan;
    private SquadFlightRoutes.Bounds routeBounds;
    private SquadFlightRoutes.Trail pending;
    private SquadFlightRoutes.Request leader;
    private UUID objective;
    private long waitUntil=Long.MIN_VALUE,soloUntil=Long.MIN_VALUE,strictUntil=Long.MIN_VALUE;
    public DroneNavigation(DroneEntity drone){this((Entity)drone);}
    public DroneNavigation(Entity actor){
        this.actor=actor;
        drone=actor instanceof DroneEntity member?member:null;
        portalFrame=drone==null?0:drone.portalFrameRevision();
    }
    // Flight goals renew at least every other tick. A removed head must not stall every flyer for a second.
    static RouteWorkBudget workBudget(World world){return BUDGETS.computeIfAbsent(world,w->new RouteWorkBudget(16,48,8,2));}
    private RouteWorkBudget budget(){return workBudget(actor.getWorld());}
    static void portalDeparted(DroneEntity drone){
        var budget=BUDGETS.get(drone.getWorld());if(budget!=null)budget.release(drone.getUuid());
        if(drone.getWorld() instanceof ServerWorld server)DroneSquadCoordinator.routes(server).forget(drone.getUuid());
    }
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
            soloUntil = strictUntil = Long.MIN_VALUE;
            pathOrigin = null;
            nextReplan = 0;
            sightChanges = TerrainChanges.subscribe(server);
            pathChanges = TerrainChanges.subscribe(server);
        }
        if(drone==null){
            if(previous==null||previous.squaredDistanceTo(actor.getBoundingBox().getCenter())<=64)return;
        }else if(portalFrame==drone.portalFrameRevision())return;
        stop();soloUntil=strictUntil=Long.MIN_VALUE;pathOrigin=null;nextReplan=0;destination=null;visibilityOrigin=null;visibilityAt=0;blockedSight=false;retryAt=actor.getWorld().getTime();expires=0;index=0;portalFrame=drone==null?0:drone.portalFrameRevision();
    }
    private void clearSquadRoute() {
        if(pending!=null)DroneSquadCoordinator.routes(observedWorld).abandon(pending);
        pending=null;leader=null;objective=null;waitUntil=Long.MIN_VALUE;routeBounds=null;
    }
    public void stop(){clearSquadRoute();budget().release(actor.getUuid());search=null;space=null;route=List.of();pathOrigin=null;previous=null;issued=Vec3d.ZERO;stalled=0;visibilityTarget=null;sightRoute=false;}
    private static boolean changed(GeometryChanges.Cursor cursor, Vec3d a, Vec3d b, int margin) {
        if (cursor == null || a == null || b == null) return false;
        if (!(a.lengthSquared()+b.lengthSquared() < 1e17)) return true;
        return cursor.poll(MathHelper.floor(Math.min(a.x,b.x))-margin, MathHelper.floor(Math.min(a.y,b.y))-margin,
                MathHelper.floor(Math.min(a.z,b.z))-margin, MathHelper.floor(Math.max(a.x,b.x))+margin,
                MathHelper.floor(Math.max(a.y,b.y))+margin, MathHelper.floor(Math.max(a.z,b.z))+margin);
    }

    public boolean occluded(Vec3d target){
        currentFrame();
        // Cache the actor's actual position in its new frame, separately from
        // the hull centre used by the ray (size and pose can change in place).
        long tick=actor.getWorld().getTime();var origin=actor.getPos();
        var sample=actor.getBoundingBox().getCenter();
        if(visibilityTarget==null||tick<visibilityAt-4||tick>=visibilityAt||target.squaredDistanceTo(visibilityTarget)>4||origin.squaredDistanceTo(visibilityOrigin)>4
                ||sample.squaredDistanceTo(visibilitySample)>4||changed(sightChanges,visibilitySample,visibilityTarget,1)){
            if(sightChanges!=null)sightChanges.reset();
            blockedSight=FlightRouteSpace.occluded(actor,target);visibilityAt=tick+4;visibilityTarget=target;visibilityOrigin=origin;visibilitySample=sample;
        }
        return blockedSight;
    }
    boolean hasRouteWork() { return search != null || !route.isEmpty() || waitUntil!=Long.MIN_VALUE; }
    Vec3d steer(Vec3d velocity,Vec3d target){return steer(velocity,target,false);}
    Vec3d steer(Vec3d velocity,Vec3d target,boolean seekSight) {
        var enemy=seekSight&&drone!=null?drone.getTarget():null;
        return steer(velocity,target,seekSight,false,enemy==null?null:enemy.getUuid());
    }
    Vec3d investigate(Vec3d velocity,Vec3d target,UUID reported) {
        return steer(velocity,target,true,true,reported);
    }
    /** Scanner and Seeker retain their weapon-specific manoeuvres in open space. */
    public Vec3d steerFlyer(Vec3d velocity,Vec3d target,boolean trackingEnemy) {
        boolean obstructed=trackingEnemy&&occluded(target);
        return steer(velocity,target,obstructed,false,null);
    }
    /** Quiet repair must not rely on vanilla terrain stalls to notice a moving-grid wall. */
    Vec3d quietSupport(Vec3d velocity,Vec3d target){return steer(velocity,target,false,false,null);}
    private int pathMargin(){return 2+MathHelper.ceil(Math.max(actor.getWidth(),actor.getHeight())*.5);}
    private boolean passageChanged() {
        return routeBounds!=null ? routeBounds.changed(pathChanges) : changed(pathChanges,pathOrigin,destination,pathMargin());
    }
    /** Only pilots with their own matching goal participate. Never acquire a target from a route. */
    private boolean join(SquadFlightRoutes.Request request,long tick,double speed) {
        if(tick<soloUntil)return false;
        var trail=DroneSquadCoordinator.routes(observedWorld).find(request,tick,drone.portalHintFloor(),
                lead->DroneSquadCoordinator.validLeader(observedWorld,drone,lead));
        if(trail==null)return false;
        if(!trail.open(tick)){
            if(waitUntil==Long.MIN_VALUE)waitUntil=tick+16;
            if(tick>=waitUntil)return false;
            // Waiting pilots hold no search slot. A lost leader or new task wakes them immediately.
            objective=request.objective();sightRoute=true;
            return true;
        }
        var candidate=new FlightRouteSpace(actor,trail.anchor);
        int entry=waypoint(trail.path(),0,cell->candidate.clearShortcut(candidate.point(cell).subtract(request.centre())));
        if(entry<0){soloUntil=tick+24;return false;}
        trail.entered(tick,speed);
        leader=trail.lead;objective=request.objective();waitUntil=Long.MIN_VALUE;
        stalled=0;space=candidate;route=trail.path();index=entry;destination=request.destination();sightRoute=true;
        expires=tick+200;pathOrigin=request.centre();pathChanges.reset();
        routeBounds=SquadFlightRoutes.Bounds.of(pathOrigin,destination,trail.anchor,route,pathMargin());
        trace("joined "+leader.pilot());
        return true;
    }
    /** Look two commands ahead in free flight, without testing past a rendezvous or
     * extending a sweep beyond the loaded-only four-block limit. */
    static Vec3d lookAhead(Vec3d velocity,double remainingSquared) {
        double speedSquared=velocity.lengthSquared();
        if(speedSquared<1e-8||speedSquared>=15.21||remainingSquared<=speedSquared)return velocity;
        double reachSquared=Math.min(15.21,Math.min(remainingSquared,speedSquared*4));
        return velocity.multiply(Math.sqrt(reachSquared/speedSquared));
    }
    private Vec3d steer(Vec3d velocity,Vec3d target,boolean seekSight,boolean investigation,UUID goalId) {
        if(actor.getWorld().isClient)return velocity;
        currentFrame();
        var centre=actor.getBoundingBox().getCenter();long tick=actor.getWorld().getTime();
        // A changed passage also wakes a failed search during its cooldown. Bound
        // restarts while a drill is running. Actual movement is swept every step.
        if (pathOrigin != null && tick >= nextReplan && passageChanged()) {
            cancel(tick,0);
            nextReplan = tick + 12;
            pathOrigin = null;
        }
        if(sightRoute&&(!seekSight || !Objects.equals(objective,goalId)
                || (leader!=null&&((investigation&&!target.equals(destination))
                || !DroneSquadCoordinator.validLeader(observedWorld,drone,leader)))))cancel(tick,0);
        if(waitUntil!=Long.MIN_VALUE&&target.squaredDistanceTo(centre)<=1)cancel(tick,0);
        if(previous!=null&&issued.lengthSquared()>1e-5) {
            double progress=centre.subtract(previous).dotProduct(issued.normalize());
            stalled=progress<issued.length()*.5?stalled+1:0;
        }
        if((search!=null||!route.isEmpty())&&(tick>expires||destination.squaredDistanceTo(target)>64))cancel(tick,2);
        // Ordinary drones and mechanoids need the same swept clearance as escorts.
        // A turn on the next tick can avoid a collision before a physical stall.
        var probe=route.isEmpty()&&search==null&&tick>=retryAt
                ?lookAhead(velocity,target.squaredDistanceTo(centre)):velocity;
        boolean danger=!FlightRouteSpace.clearMovement(actor,probe);
        boolean directBlocked=danger&&(probe==velocity||!FlightRouteSpace.clearMovement(actor,velocity));
        if(danger&&route.isEmpty())stalled=Math.max(stalled,3);
        if(!route.isEmpty()&&stalled>=3){
            // Vanilla may resolve a diagonal one axis at a time or a crowd may
            // obstruct it. Re-anchor here and keep the next route conservative.
            soloUntil=strictUntil=tick+40;
            if(leader==null&&objective!=null)DroneSquadCoordinator.routes(observedWorld).forget(actor.getUuid());
            cancel(tick,0);
        }
        Vec3d result=directBlocked?Vec3d.ZERO:velocity;
        if(!route.isEmpty()) {
            while(index<route.size()&&space.point(route.get(index)).squaredDistanceTo(centre)<.0004)index++;
            if(index>=route.size())cancel(tick,20);
            else {
                // Smooth short turns for solo flyers too. Revalidate against current moving hulls.
                int next=waypoint(route,index,cell->{
                    var offset=space.point(cell).subtract(centre);
                    return tick<strictUntil ? space.clearActual(offset) : space.clearShortcut(offset);
                });
                if(next<0){
                    // A moving hull may plug a shared passage without a terrain edit. Do not
                    // keep rejoining the blocked route or invite more pilots into that opening.
                    if(leader!=null)soloUntil=tick+24;
                    else if(objective!=null)DroneSquadCoordinator.routes(observedWorld).forget(actor.getUuid());
                    trace("blocked waypoint");cancel(tick,4);result=Vec3d.ZERO;
                }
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
                stalled=0;route=search.path();trace("found "+route);index=0;search=null;budget().release(actor.getUuid());
                var anchor=space.point(route.get(0));
                routeBounds=SquadFlightRoutes.Bounds.of(pathOrigin,destination,anchor,route,pathMargin());
                if(pending!=null){
                    DroneSquadCoordinator.routes(observedWorld).publish(pending,tick,route,routeBounds,velocity.length());
                    pending=null;
                }
            }else if(search.status()!=BoundedFlightPath.Status.SEARCHING){trace("search ended "+search.status()+" visited="+search.visitedCells());cancel(tick,40);}
            result=Vec3d.ZERO;
        }else if(route.isEmpty()&&(stalled>=3||seekSight)&&tick>=retryAt&&target.squaredDistanceTo(centre)>1) {
            var request=goalId!=null&&drone.canOperate()&&!drone.isAiDisabled()
                    ? new SquadFlightRoutes.Request(actor.getUuid(),portalFrame,goalId,investigation,centre,target,
                            actor.getWidth(),actor.getHeight()) : null;
            if(request!=null&&join(request,tick,velocity.length())){
                previous=centre;issued=Vec3d.ZERO;return issued;
            }
            waitUntil=Long.MIN_VALUE;
            if(budget().begin(actor.getUuid(),tick)) {
                destination=target;sightRoute=seekSight;objective=goalId;space=new FlightRouteSpace(actor);
                pathOrigin=centre;
                if(pathChanges!=null)pathChanges.reset();
                var anchor=space.point(new BoundedFlightPath.Cell(0,0,0));
                if(!space.clearActual(anchor.subtract(centre))){cancel(tick,20);var fallback=directBlocked?Vec3d.ZERO:velocity;previous=centre;issued=fallback;return fallback;}
                if(request!=null)pending=DroneSquadCoordinator.routes(observedWorld).begin(request,tick,anchor,TerrainChanges.subscribe(observedWorld));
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
        Vec3d separation=search==null&&drone!=null?DroneSwarmAi.closeSeparation(drone,result):Vec3d.ZERO;
        if(separation.lengthSquared()>1e-8&&velocity.lengthSquared()>1e-8){
            double speed=velocity.length();var adjusted=result.add(separation.multiply(Math.min(.12,speed*.4)));
            if(adjusted.lengthSquared()>speed*speed)adjusted=adjusted.normalize().multiply(speed);
            if(FlightRouteSpace.clearMovement(actor,adjusted))result=adjusted;
            else{var escape=separation.multiply(Math.min(.12,speed*.4));if(FlightRouteSpace.clearMovement(actor,escape))result=escape;}
        }
        // The unmodified velocity already passed the full sweep above. Only probe a changed
        // command again, so open-space Scanner and Seeker flight needs one sweep per update.
        if(result!=velocity&&result!=Vec3d.ZERO
                && !(route.isEmpty()||tick<strictUntil ? FlightRouteSpace.clearMovement(actor,result) : space.clearShortcut(result)))
            result=Vec3d.ZERO;
        previous=centre;issued=result;return result;
    }
    /** Three sweeps at most. A blocked longer segment may still have a safe prefix. */
    static int waypoint(List<BoundedFlightPath.Cell> route,int index,
                        java.util.function.Predicate<BoundedFlightPath.Cell> clear){
        for(int i=Math.min(route.size()-1,index+2);i>=index;i--)if(clear.test(route.get(i)))return i;
        return -1;
    }
    private void trace(String message){if(TRACE)com.terminaldetector.drmd.DescentMod.LOGGER.info("[drmd route] {} role={} pos={} stalled={}",message,drone==null?actor.getType():drone.getRole().id,actor.getPos(),stalled);}
    private void cancel(long tick,int delay){clearSquadRoute();trace("cancel delay="+delay);budget().release(actor.getUuid());search=null;route=List.of();space=null;sightRoute=false;retryAt=tick+delay;}
}
