package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.access.*;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.*;
import net.minecraft.world.World;

/** Loaded-only swept clearance. Routes are advisory; normal entity/hull collisions remain authoritative. */
public final class FlightRouteSpace implements BoundedFlightPath.Space {
    private static final int MAX_COVER_BODIES=32;
    private final Entity actor;
    private final World world;
    private final Vec3d origin;
    private final Box initial;
    FlightRouteSpace(Entity actor){this(actor,null);}
    FlightRouteSpace(Entity actor,Vec3d sharedAnchor){
        this.actor=actor;world=actor.getWorld();var actual=actor.getBoundingBox();var centre=actual.getCenter();
        origin=sharedAnchor!=null ? sharedAnchor : anchor(centre,delta->clear(actual,delta));
        initial=actual.offset(origin.subtract(centre));
    }
    /**
     * An even-width shaft may contain an actor while every half-integer centre intersects its walls.
     * Preserve the local offset on constrained axes, aligning free axes first. All eight candidates
     * lie within the same block. A failed final clearance still prevents route admission.
     */
    static Vec3d anchor(Vec3d centre,java.util.function.Predicate<Vec3d> clear){
        var grid=Vec3d.ofCenter(BlockPos.ofFloored(centre));
        // Try three, then two, then one snapped axis. An already aligned axis cannot add a choice.
        int aligned=(grid.x==centre.x?1:0)|(grid.y==centre.y?2:0)|(grid.z==centre.z?4:0);
        for(int mask:SNAP_MASKS){
            if((mask&aligned)!=aligned||mask==aligned)continue;
            var point=new Vec3d((mask&1)!=0?grid.x:centre.x,(mask&2)!=0?grid.y:centre.y,(mask&4)!=0?grid.z:centre.z);
            if(clear.test(point.subtract(centre)))return point;
        }
        return centre;
    }
    private static final int[] SNAP_MASKS={7,3,5,6,1,2,4};
    Vec3d point(BoundedFlightPath.Cell c){return origin.add(c.x(),c.y(),c.z());}
    /** Local combat probe only. Unknown/distant volumes never initiate a search or load chunks. */
    static boolean occluded(Entity actor,Vec3d target){
        World world=actor.getWorld();var from=actor.getBoundingBox().getCenter();
        if(!CubicAvailability.onWorldThread(world)||!Double.isFinite(target.squaredDistanceTo(from))||target.squaredDistanceTo(from)>32*32)return false;
        // Shape evaluation can sample a neighbour beyond the cube traversed by the ray.
        if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(world,from,target))return false;
        if(world.raycast(new net.minecraft.world.RaycastContext(from,target,net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,actor)).getType()==net.minecraft.util.hit.HitResult.Type.BLOCK)return true;
        var bodies=BodySpatialIndex.query(world,new Box(from,target).expand(1e-6));if(bodies.size()>32)return false;
        for(var body:bodies)if(body.raycast(from,target).isPresent())return true;
        return false;
    }
    /** Known cover only. Clamp queries to the existing loaded collision-shape halo before
     * asking Vanilla or actual physical hull geometry; an unavailable tail is not a wall. */
    static double coverDistance(DroneEntity drone,Vec3d from,Vec3d direction,double range){return coverDistance((Entity)drone,from,direction,range);}
    static double coverDistance(Entity actor,Vec3d from,Vec3d direction,double range){
        World world=actor.getWorld();double length=direction.lengthSquared();
        if(!CubicAvailability.onWorldThread(world)||!Double.isFinite(from.lengthSquared())
            ||!Double.isFinite(length)||length<1e-8||!Double.isFinite(range)||range<=0||range>32)return Double.POSITIVE_INFINITY;
        var end=com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedEnd(world,from,from.add(direction.normalize().multiply(range)));
        if(from.squaredDistanceTo(end)<1e-10)return Double.POSITIVE_INFINITY;
        var hit=world.raycast(new net.minecraft.world.RaycastContext(from,end,net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,actor));
        double nearest=hit.getType()==net.minecraft.util.hit.HitResult.Type.BLOCK?from.distanceTo(hit.getPos()):Double.POSITIVE_INFINITY;
        var bodies=BodySpatialIndex.query(world,new Box(from,end).expand(1e-6));
        // Too many physical candidates leave their cover unknown. Ordinary movement still
        // performs its own conservative hull collision checks; no route becomes free here.
        if(bodies.size()>MAX_COVER_BODIES)return nearest;
        for(var body:bodies){var point=body.raycast(from,end);if(point.isPresent())nearest=Math.min(nearest,from.distanceTo(point.get()));}
        return nearest;
    }
    /** Shared actual LOS; unknown material/hull geometry is never permission to fire or start an ability. */
    public static boolean clearSight(Entity actor,Vec3d from,Vec3d target,double range){return clearSight(actor,from,target,range,false);}
    static boolean clearSight(Entity actor,Vec3d from,Vec3d target,double range,boolean freshBodies){
        World world=actor.getWorld();double distance=target.squaredDistanceTo(from);
        if(!CubicAvailability.onWorldThread(world)||!Double.isFinite(distance)||!Double.isFinite(range)
            ||range<=0||range>128||distance>range*range
            ||!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(world,from,target))return false;
        if(world.raycast(new net.minecraft.world.RaycastContext(from,target,net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
            net.minecraft.world.RaycastContext.FluidHandling.NONE,actor)).getType()!=net.minecraft.util.hit.HitResult.Type.MISS)return false;
        var bodies=BodySpatialIndex.query(world,new Box(from,target).expand(1e-6));if(bodies.size()>MAX_COVER_BODIES)return false;
        for(var body:bodies){if(freshBodies&&(body.boardingMotionPaused()||world instanceof net.minecraft.server.world.ServerWorld server&&server.getEntity(body.getUuid())!=body))return false;
            if(body.physicsRaycast(from,target).isPresent())return false;}
        return true;
    }
    @Override public boolean clear(BoundedFlightPath.Cell a,BoundedFlightPath.Cell b) {
        return clear(initial.offset(a.x(),a.y(),a.z()),point(b).subtract(point(a)));
    }
    boolean clearActual(Vec3d displacement){return clear(actor.getBoundingBox(),displacement);}
    /** Only planned shortcuts use a diagonal narrow phase. Axis-aligned A* edges
     * and other callers keep their cheap, conservative full-volume check. */
    boolean clearShortcut(Vec3d displacement){
        return clear(actor,world,actor.getBoundingBox(),displacement,true);
    }
    private static double entry(double a0,double a1,double b0,double b1,double velocity){
        if(velocity>0)return (b0-a1)/velocity;
        if(velocity<0)return (b1-a0)/velocity;
        return a1<=b0 || a0>=b1 ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
    }
    /** Simultaneous overlap on all three axes during [0,1]. The time of exit
     * is minus the entry time when travelling backwards. Grazing is allowed. */
    static boolean crosses(Box hull,Vec3d delta,Box obstacle){
        double begin=Math.max(0,Math.max(entry(hull.minX,hull.maxX,obstacle.minX,obstacle.maxX,delta.x),
                Math.max(entry(hull.minY,hull.maxY,obstacle.minY,obstacle.maxY,delta.y),
                         entry(hull.minZ,hull.maxZ,obstacle.minZ,obstacle.maxZ,delta.z))));
        if(begin>=1)return false;
        double end=Math.min(1,-Math.max(entry(hull.minX,hull.maxX,obstacle.minX,obstacle.maxX,-delta.x),
                Math.max(entry(hull.minY,hull.maxY,obstacle.minY,obstacle.maxY,-delta.y),
                         entry(hull.minZ,hull.maxZ,obstacle.minZ,obstacle.maxZ,-delta.z))));
        return begin<end;
    }
    public static boolean clearMovement(Entity actor,Vec3d delta){return clear(actor,actor.getWorld(),actor.getBoundingBox(),delta);}
    /** Probe a later segment of a committed move using the same hull and loaded-only checks. */
    public static boolean clearMovementFrom(Entity actor,Vec3d centre,Vec3d delta){
        var box=actor.getBoundingBox();
        return clear(actor,actor.getWorld(),box.offset(centre.subtract(box.getCenter())),delta);
    }
    /** A search edge starts at a previously admitted position. Query only the newly
     * entered terrain, but always require the full loaded halo and sweep real hulls.
     * Actual movement and waypoint revalidation use the full-volume path. */
    static boolean clearAxisEdge(Entity actor,Vec3d centre,Vec3d delta){
        var box=actor.getBoundingBox();
        return clear(actor,actor.getWorld(),box.offset(centre.subtract(box.getCenter())),delta,false,true);
    }
    /** The occupied envelope includes the attached module. Detached modules
     * remain physical obstacles like every other independent BlockBody. */
    static boolean clearCarrier(Entity actor,Entity attached,Box occupied,Vec3d delta){
        return clear(actor,actor.getWorld(),occupied,delta,false,true,attached);
    }

    /** Omit the suspension band only on axis-aligned floors, walls and ceilings.
     * Support itself is checked separately by TripodSupport.prospect. */
    static Box chassis(Box b,Vec3d up,double step){
        return new Box(b.minX+(up.x>.999?step:0),b.minY+(up.y>.999?step:0),b.minZ+(up.z>.999?step:0),
                b.maxX-(up.x<-.999?step:0),b.maxY-(up.y<-.999?step:0),b.maxZ-(up.z<-.999?step:0));
    }
    public static boolean clearStride(Entity actor,Vec3d up,double step,Vec3d delta){
        return clear(actor,actor.getWorld(),chassis(actor.getBoundingBox(),up,step),delta,false,true);
    }
    static Box leadingFace(Box b,Box swept,int axis,double motion){
        return switch(axis){
            case 0 -> new Box(motion>0?b.maxX:swept.minX,swept.minY,swept.minZ,
                    motion>0?swept.maxX:b.minX,swept.maxY,swept.maxZ);
            case 1 -> new Box(swept.minX,motion>0?b.maxY:swept.minY,swept.minZ,
                    swept.maxX,motion>0?swept.maxY:b.minY,swept.maxZ);
            default -> new Box(swept.minX,swept.minY,motion>0?b.maxZ:swept.minZ,
                    swept.maxX,swept.maxY,motion>0?swept.maxZ:b.minZ);
        };
    }
    private boolean clear(Box from,Vec3d delta){return clear(actor,world,from,delta);}
    private static boolean clear(Entity actor,World world,Box from,Vec3d delta) {
        return clear(actor,world,from,delta,false);
    }
    private static boolean clear(Entity actor,World world,Box from,Vec3d delta,boolean shortcut) {
        return clear(actor,world,from,delta,shortcut,false);
    }
    private static boolean clear(Entity actor,World world,Box from,Vec3d delta,boolean shortcut,boolean leadingOnly) {
        return clear(actor,world,from,delta,shortcut,leadingOnly,null);
    }
    private static boolean clear(Entity actor,World world,Box from,Vec3d delta,boolean shortcut,boolean leadingOnly,Entity attached) {
        if(!CubicAvailability.onWorldThread(world)||!Double.isFinite(delta.lengthSquared())||delta.lengthSquared()>16)return false;
        Box swept=from.union(from.offset(delta)).contract(1e-6),halo=swept.expand(1);
        // A vanilla scale attribute can make an otherwise bounded probe enormous.
        // The largest normal walker (29 x 50 x 29) fits with its entire stride.
        if(swept.getLengthX()>64||swept.getLengthY()>64||swept.getLengthZ()>64
                ||swept.getLengthX()*swept.getLengthY()*swept.getLengthZ()>65536)return false;
        if(swept.minY<world.getBottomY()||swept.maxY>world.getTopY()||!world.getWorldBorder().contains(swept))return false;
        var access=WorldAccess.of(world);
        for(int x=MathHelper.floor(halo.minX)>>4;x<=MathHelper.floor(halo.maxX)>>4;x++)
            for(int y=MathHelper.floor(halo.minY)>>4;y<=MathHelper.floor(halo.maxY)>>4;y++)
                for(int z=MathHelper.floor(halo.minZ)>>4;z<=MathHelper.floor(halo.maxZ)>>4;z++)
                    if(!access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
        if(leadingOnly){
            // One slab per moving axis. A 29 x 50 x 29 walker should not rescan
            // its entire occupied interior when choosing each new foothold.
            for(int i=0;i<3;i++){
                double motion=i==0?delta.x:i==1?delta.y:delta.z;
                if(Math.abs(motion)>1e-6&&world.getBlockCollisions(actor,leadingFace(from,swept,i,motion))
                        .iterator().hasNext())return false;
            }
        }else if(!clearTerrain(actor,world,from,delta,shortcut,swept))return false;
        var bodies=BodySpatialIndex.query(world,swept);if(bodies.size()>32)return false;
        var centre=from.getCenter();var half=new Vec3(from.getLengthX()/2,from.getLengthY()/2,from.getLengthZ()/2);
        var box=new OrientedBox(new Vec3(centre.x,centre.y,centre.z),half,Quat.IDENTITY);
        var move=new Vec3(delta.x,delta.y,delta.z);
        for(var body:bodies)if(body!=actor&&body!=attached
                &&body.collisionQuery().sweep(box,move,new Vec3(0,0,0),true).isPresent())return false;
        return true;
    }
    private static boolean clearTerrain(Entity actor,World world,Box from,Vec3d delta,boolean shortcut,Box swept){
        var collisions=world.getBlockCollisions(actor,swept).iterator();
        if(collisions.hasNext()){
            if(!shortcut || (delta.x==0?0:1)+(delta.y==0?0:1)+(delta.z==0?0:1)<2)return false;
            var hull=from.contract(1e-6);
            int budget=32;
            do{
                var shape=collisions.next();
                if(--budget<0)return false;
                if(!crosses(hull,delta,shape.getBoundingBox()))continue;
                for(var obstacle:shape.getBoundingBoxes())
                    if(--budget<0 || crosses(hull,delta,obstacle))return false;
            }while(collisions.hasNext());
        }
        return true;
    }
}
