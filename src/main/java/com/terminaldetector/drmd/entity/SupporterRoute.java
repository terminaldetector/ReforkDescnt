package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.ai.RouteWorkBudget;
import com.terminaldetector.drmd.ai.FlightRouteSpace;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.dungeon.FacilityReactorFight;
import com.terminaldetector.drmd.world.subspace.SubspaceLayout;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-owned guidance. The helper flies half a block above each planned
 * player foot position. Never moves either entity or requests chunk tickets. */
public final class SupporterRoute {
    private static final int RANGE=64, MAX_NODES=3072, MAX_POPS=1200;
    private static final Direction[] AXES={Direction.UP,Direction.WEST,Direction.EAST,
            Direction.NORTH,Direction.SOUTH,Direction.DOWN};
    private static final Map<ServerWorld,RouteWorkBudget> BUDGETS=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerPlayerEntity,Trail> TRAILS=Collections.synchronizedMap(new WeakHashMap<>());

    private static final class Trail {
        Identifier dimension;
        long last;
        final ArrayDeque<BlockPos> steps=new ArrayDeque<>();
    }

    /** Called while following too. A transfer, relog or loss of the owner
     * breaks the trail rather than suggesting a way back through a wall. */
    public static void remember(ServerPlayerEntity owner) {
        var world=owner.getServerWorld();
        if (!world.getServer().isOnThread() || owner.isRemoved() || !owner.isAlive()) return;
        var dimension=world.getRegistryKey().getValue();
        var trail=TRAILS.computeIfAbsent(owner,p->new Trail());
        long now=world.getTime();
        var pos=owner.getBlockPos();
        var previous=trail.steps.peekLast();
        if (!dimension.equals(trail.dimension) || now<trail.last || now-trail.last>40
                || previous!=null && previous.getSquaredDistance(pos)>144) trail.steps.clear();
        trail.last=now;
        trail.dimension=dimension;
        if (trail.steps.isEmpty() || previous.getSquaredDistance(pos)>=4) {
            if (trail.steps.size()==128) trail.steps.removeFirst();
            trail.steps.addLast(pos.toImmutable());
        }
    }

    private record Door(BlockPos lower,BlockState state,Box panel,Vec3d approach,Vec3d departure) {}
    private record Hop(Vec3d at,Door door) {}
    private record Node(BlockPos pos,Node parent,int distance,int score,int order,Door door) {}
    private final ServerWorld world;
    private final ServerPlayerEntity owner;
    private final RouteWorkBudget budget;
    private final UUID request=UUID.randomUUID();
    private final PriorityQueue<Node> open=new PriorityQueue<>(Comparator.comparingInt(Node::score).thenComparingInt(Node::order));
    private final HashSet<BlockPos> visited=new HashSet<>();
    private final HashMap<BlockPos,Integer> trail=new HashMap<>();
    private final ArrayDeque<Hop> path=new ArrayDeque<>();
    private final ArrayDeque<Vec3d> passed=new ArrayDeque<>();
    private BlockPos skyExit;
    private long checkSkyAt;
    private final HashSet<BlockPos> denied=new HashSet<>();
    private Door waiting;
    private int waitingTicks;
    private long deadline,pausedAt=Long.MIN_VALUE;
    private BlockPos origin;
    private FacilityReactorFight.Facility mission;
    private final BlockPos gate;
    private final boolean inbound;
    public enum Order { EXIT, OBJECTIVE, CACHE, MIRRORS }
    private final Order orderType;
    private final java.util.List<BlockPos> shortcuts;
    private BlockPos destination;
    private java.lang.ref.WeakReference<net.minecraft.block.entity.BlockEntity> cacheStorage;
    private long refresh;
    private boolean returnGate;
    private int objectiveStage;
    private Node sky, back;
    private int pops, order, backIndex=Integer.MAX_VALUE, retries;
    private boolean done, failed, trailOnly;
    private Vec3d step;
    private int stalled;
    private double best;

    public SupporterRoute(ServerWorld world,Vec3d start,ServerPlayerEntity owner) {
        this(world,start,owner,false);
    }

    public SupporterRoute(ServerWorld world,Vec3d start,ServerPlayerEntity owner,boolean objective) {
        this(world,start,owner,objective?Order.OBJECTIVE:Order.EXIT);
    }

    public SupporterRoute(ServerWorld world,Vec3d start,ServerPlayerEntity owner,Order orderType) {
        this.world=world;
        this.owner=owner;
        deadline=world.getTime()+600;
        budget=BUDGETS.computeIfAbsent(world,w->new RouteWorkBudget(12,48,12));
        this.orderType=orderType;
        var room=valid(start)?SubspaceSystem.insideOrigin(owner):null;
        inbound=room==null && objective() && valid(start);
        gate=inbound?SubspaceSystem.guidedGate(owner,true):room;
        shortcuts=room==null?java.util.List.of():SubspaceSystem.shortcut(world);
        if (!valid(start) || orderType!=Order.EXIT && gate==null) { failed=true; return; }
        if (gate!=null) {
            destination=target();
            if(destination==null){ failed=true; return; }
            // chart() has verified a loaded storage block, including legacy barrels.
            // Keep its identity only while the route is active, never a chunk ticket.
            if(cache())cacheStorage=new java.lang.ref.WeakReference<>(world.getBlockEntity(destination));
            refresh=world.getTime()+20;
            begin(start);
            return;
        }
        remember(owner);
        int index=0;
        for (var p:TRAILS.get(owner).steps) {
            if (p.getSquaredDistance(owner.getBlockPos())>=36) trail.putIfAbsent(p,index);
            index++;
        }
        begin(start);
    }

    public boolean expedition(){return gate!=null;}
    public boolean objective(){return orderType==Order.OBJECTIVE;}
    public boolean mirrors(){return orderType==Order.MIRRORS;}
    public boolean cache(){return orderType==Order.CACHE;}
    boolean cachePresent(){
        var original=cacheStorage==null?null:cacheStorage.get();
        return original!=null && !original.isRemoved() && WorldAccess.of(world).readIfLoaded(destination).isPresent()
                && world.getBlockEntity(destination)==original;
    }
    boolean returnGate(){return returnGate;}
    boolean inside(){return gate!=null && gate.equals(inbound?SubspaceSystem.guidedGate(owner,true):SubspaceSystem.insideOrigin(owner));}
    void cancel(){budget.release(request);}

    /** While waiting for the pilot, yield the queue head to other guides. Search
     * resumes with its existing frontier on the next call to search(). */
    void pause(){
        if(pausedAt==Long.MIN_VALUE)pausedAt=world.getTime();
        budget.release(request);
    }

    /** The pilot may lose sight of the guide around a bend. Show the furthest
     * visible point of the next three passed steps, never a shortcut through a wall. */
    Vec3d marker() {
        if (passed.size()<2 || failed || done) return null;
        var eye=owner.getEyePos();
        Vec3d nearest=null;
        double bestDistance=12*12;
        for(var point:passed){
            double distance=eye.squaredDistanceTo(point);
            if(distance<=bestDistance){bestDistance=distance;nearest=point;}
        }
        if(nearest==null)return null;
        Vec3d visible=null, previous=null;
        int work=3;
        for(var point:passed){
            if(previous==null && point!=nearest)continue;
            if(work--==0 || !clear(previous==null?point:previous,point,true))break;
            var mark=point.add(0,.45,0);
            if(!FlightRouteSpace.clearSight(owner,eye,mark,12))break;
            previous=point;
            visible=mark;
        }
        return visible;
    }

    // Approach from the room side. The pilot, not the guide, must cross the return plane.
    private BlockPos target(){
        if(mirrors()){
            var chart=SubspaceSystem.chart(owner);
            return chart==null?null:chart.alcove();
        }
        if(cache()){
            if(cacheStorage!=null)return cachePresent()?destination:null;
            var chart=SubspaceSystem.chart(owner);
            return chart==null?null:chart.cache();
        }
        var view=objective()?SubspaceSystem.view(owner):null;
        objectiveStage=view==null?5:view.objective();
        returnGate=objectiveStage==5;
        if(inbound)return objectiveStage==1 && gate.equals(SubspaceSystem.guidedGate(owner,true))?gate.north(2):null;
        if(returnGate)return gate.equals(SubspaceSystem.guidedGate(owner,false))?gate.south(2):null;
        return switch(objectiveStage){
            case 2,3,4 -> view.target();
            default -> null;
        };
    }

    public boolean done() { return done; }
    public boolean failed() { return failed; }
    public boolean trailOnly() { return trailOnly; }

    private boolean valid(Vec3d current) {
        return world.getServer().isOnThread() && owner.getWorld()==world && owner.isAlive()
                && !owner.isRemoved() && Double.isFinite(current.lengthSquared());
    }

    private static Vec3d waypoint(BlockPos feet) { return Vec3d.ofCenter(feet); }

    private void begin(Vec3d start) {
        path.clear(); visited.clear(); open.clear(); passed.clear();
        skyExit=null;
        sky=back=null;
        backIndex=Integer.MAX_VALUE;
        pops=order=0;
        trailOnly=false;
        step=null;
        waiting=null;
        waitingTicks=0;
        origin=null;
        var base=BlockPos.ofFloored(start);
        for (var p:new BlockPos[]{base,base.down(),base.up()}) {
            var centre=waypoint(p);
            if (clear(start,centre,false) && clear(centre,centre,true)) { origin=p; break; }
        }
        if (origin==null || !budget.begin(request,world.getTime())) { fail(); return; }
        if(gate!=null){
            if(!inRange(destination)){ fail(); return; }
            add(origin,null,null);
            return;
        }
        mission=null;
        int checked=0;
        for (var f:FacilityReactorFight.all()) {
            if (++checked>256) break;
            if (f.phase!=FacilityReactorFight.Phase.BREACH || f.exit==null
                    || !world.getRegistryKey().getValue().equals(f.dim) || !inRange(f.exit)) continue;
            if (mission==null || origin.getSquaredDistance(f.exit)<origin.getSquaredDistance(mission.exit)) mission=f;
        }
        add(origin,null,null);
    }

    private boolean inRange(BlockPos p) {
        if(inbound){
            // From behind the panel, route around an edge instead of across the trigger.
            if(p.getZ()==gate.getZ() && Math.abs(p.getX()-gate.getX())<=2
                    && p.getY()>=gate.getY()-3 && p.getY()<=gate.getY()+2)return false;
        }else if(gate!=null){
            if(!SubspaceLayout.contains(p.getX()-gate.getX(),p.getY()-gate.getY(),p.getZ()-gate.getZ()))return false;
            // Never cut through the return aperture or a shortcut while leading a pilot.
            if(p.getZ()<=gate.getZ() && origin.getZ()>gate.getZ())return false;
            for(var shortcut:shortcuts){
                if(Math.abs(shortcut.getX()-p.getX())<=2 && Math.abs(shortcut.getY()-p.getY())<=2
                        && Math.abs(shortcut.getZ()-p.getZ())<=2
                        && p.getSquaredDistance(shortcut)<=origin.getSquaredDistance(shortcut))return false;
            }
        }
        return Math.abs(origin.getX()-p.getX())<=RANGE && Math.abs(origin.getY()-p.getY())<=RANGE
                && Math.abs(origin.getZ()-p.getZ())<=RANGE;
    }

    private void add(BlockPos p, Node previous, Door door) {
        int distance=previous==null?0:previous.distance()+(door==null?1:2);
        // A mission has a known direction. For a cave the exit can be on any
        // face: prefer rising corridors, still explore horizontal forks and dips.
        int estimate=destination!=null ? 2*p.getManhattanDistance(destination) : mission==null ? origin.getY()-p.getY() : 2*p.getManhattanDistance(mission.exit);
        visited.add(p);
        open.add(new Node(p,previous,distance,distance+estimate,order++,door));
    }

    private void fail() { failed=true; budget.release(request); }

    private boolean outside(BlockPos p) {
        if (!world.getDimension().hasSkyLight() || world.getDimension().hasCeiling()) return false;
        var column=CubicAvailability.fullColumnAt(world,new D6ChunkPos(p.getX()>>4,p.getY()>>4,p.getZ()>>4));
        if(column==null || column.sampleHeightmap(Heightmap.Type.WORLD_SURFACE,p.getX(),p.getZ())>=p.getY()
                || !world.isSkyVisible(p))return false;
        // A moving deck over an otherwise open shaft is absent from the terrain
        // heightmap. Check the pilot's immediate ascent against loaded hulls only.
        double width=Math.max(.75,owner.getWidth());
        return freeOfHulls(Box.of(Vec3d.ofBottomCenter(p).add(0,4,0),width,8,width).contract(1e-6));
    }

    private void finish(Node node,boolean retracing) {
        budget.release(request);
        open.clear(); visited.clear();
        trailOnly=retracing;
        if(!retracing && destination==null && (mission==null || node.pos().getSquaredDistance(mission.exit)>4)){
            skyExit=node.pos();
            checkSkyAt=world.getTime()+10;
        }
        for (var n=node;n!=null;n=n.parent()) {
            path.addFirst(new Hop(waypoint(n.pos()),null));
            if (n.door()!=null) {
                path.addFirst(new Hop(n.door().departure(),null));
                path.addFirst(new Hop(n.door().approach(),n.door()));
            }
        }
    }

    // Only candidates within interaction distance need a ray. Test from the pilot's
    // prospective eye, not from the drone's current location on the other side of the room.
    private boolean visibleApproach(BlockPos feet) {
        if(feet.getSquaredDistance(destination)>(returnGate||inbound||cache()||mirrors()?1:4))return false;
        var mark=returnGate||inbound?gate:destination;
        var eye=Vec3d.ofBottomCenter(feet).add(0,owner.getEyeHeight(owner.getPose()),0);
        var end=waypoint(mark);
        var corridor=new Box(eye,end).expand(1e-6);
        if(!loadedHalo(corridor))return false;
        var hit=world.raycast(new RaycastContext(eye,end,RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,owner));
        // Only the energy node, vault and storage are solid interaction targets.
        // The active portal aperture and the encounter waypoint should be clear.
        boolean solid=cache() || objectiveStage==2 || objectiveStage==4;
        if(solid ? hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(mark)
                 : hit.getType()!=HitResult.Type.MISS)return false;
        var bodies=BodySpatialIndex.query(world,corridor);
        if(bodies.size()>32)return false;
        for(var body:bodies)if(body.physicsRaycast(eye,hit.getPos()).isPresent())return false;
        return true;
    }

    private void search() {
        long now=world.getTime();
        if (now>deadline || !budget.begin(request,now)) { fail(); return; }
        int work=budget.take(request,now);
        while (work-->0 && !open.isEmpty() && pops<MAX_POPS) {
            Node n=open.remove();
            pops++;
            var p=n.pos();
            // The procedural marker can be solid. Use the same proximity
            // trigger as FacilityReactorFight, with margin for following it.
            if (mission!=null && p.getSquaredDistance(mission.exit)<=4) { finish(n,false); return; }
            if(destination!=null && visibleApproach(p)){finish(n,false);return;}
            if (destination==null && sky==null && outside(p)) {
                if (mission==null) { finish(n,false); return; }
                sky=n;
            }
            Integer i=trail.get(p);
            if (i!=null && i<backIndex) { backIndex=i; back=n; }
            for (var direction:AXES) {
                if (visited.size()>=MAX_NODES) break;
                var next=p.offset(direction);
                if (!inRange(next) || visited.contains(next)) continue;
                if (clear(waypoint(p),waypoint(next),true)) add(next,n,null);
                else if (direction.getAxis()!=Direction.Axis.Y) tryDoor(n,next,direction);
            }
        }
        if (open.isEmpty() || pops>=MAX_POPS) {
            if (sky!=null) finish(sky,false);
            else if (back!=null) finish(back,true);
            else fail();
        }
    }

    /** Only an intact, matching pair of ordinary vanilla wooden door halves.
     * The guide never writes either half. Permission to try is not permission
     * to travel: every real movement below still tests the current collision. */
    private BlockState woodenDoor(BlockPos lower) {
        var access=WorldAccess.of(world);
        var state=access.readIfLoaded(lower).orElse(null);
        if (state==null || state.getBlock().getClass()!=DoorBlock.class
                || !state.isIn(BlockTags.WOODEN_DOORS)
                || !"minecraft".equals(Registries.BLOCK.getId(state.getBlock()).getNamespace())
                || state.get(Properties.DOUBLE_BLOCK_HALF)!=DoubleBlockHalf.LOWER
                || state.with(Properties.DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER)
                    !=access.readIfLoaded(lower.up()).orElse(null)) return null;
        return state;
    }

    private boolean mayOpen(BlockPos lower) {
        return WorldEditSafety.mayChange(world,lower,owner) && WorldEditSafety.mayChange(world,lower.up(),owner)
                && owner.canModifyAt(world,lower) && owner.canModifyAt(world,lower.up());
    }

    /** One edge across a doorway. Shift both ends of the crossing to the
     * centre of the actual open gap (3/32 off the normal grid for a 3/16 leaf). */
    private void tryDoor(Node node,BlockPos lower,Direction direction) {
        var exit=lower.offset(direction);
        if (denied.contains(lower) || !inRange(exit) || visited.contains(exit)) return;
        var state=woodenDoor(lower);
        if (state==null || state.get(Properties.HORIZONTAL_FACING).getAxis()!=direction.getAxis()) return;
        boolean closed=!state.get(Properties.OPEN);
        if (closed && (state.get(Properties.POWERED) || !mayOpen(lower))) return;
        var leaf=state.with(Properties.OPEN,true).getCollisionShape(world,lower).getBoundingBox();
        double shiftX=leaf.getLengthX()<1 ? Math.copySign(leaf.getLengthX()/2,.5-leaf.getCenter().x) : 0;
        double shiftZ=leaf.getLengthZ()<1 ? Math.copySign(leaf.getLengthZ()/2,.5-leaf.getCenter().z) : 0;
        if (Math.max(.75,owner.getWidth())>1-Math.min(leaf.getLengthX(),leaf.getLengthZ())) return;
        var before=waypoint(node.pos());
        var after=waypoint(exit);
        var enter=before.add(shiftX,0,shiftZ);
        var leave=after.add(shiftX,0,shiftZ);
        var panel=state.with(Properties.OPEN,false).getCollisionShape(world,lower).getBoundingBox().offset(lower);
        if (!clear(before,enter,true) || !clear(leave,after,true)
                || !clear(enter,leave,true,closed?panel:null)) return;
        add(exit,node,new Door(lower,state,panel,enter,leave));
    }

    /** Called after next(). An owner must be able to interact normally and
     * the flare implementation must revalidate all conditions on impact. */
    public Vec3d doorTarget(Vec3d current) {
        if (waiting==null || failed || done || !valid(current)
                || current.squaredDistanceTo(waiting.approach())>.04
                || !owner.getMainHandStack().isEmpty() || owner.isUsingItem() || owner.isSneaking()) return null;
        var lower=waiting.lower();
        if (woodenDoor(lower)!=waiting.state().with(Properties.OPEN,false) || !mayOpen(lower)
                || !owner.canInteractWithBlockAt(lower,0)) return null;
        return waiting.panel().getCenter();
    }

    private void reroute(Vec3d current) {
        if (++retries>2) fail();
        else begin(current);
    }

    /** null means searching, complete or unavailable. The caller owns propulsion. */
    public Vec3d next(Vec3d current) {
        if (done || failed) return null;
        if (!valid(current)) { fail(); return null; }
        if(pausedAt!=Long.MIN_VALUE){
            deadline+=Math.max(0L,world.getTime()-pausedAt);
            pausedAt=Long.MIN_VALUE;
        }
        if(gate!=null && world.getTime()>=refresh){
            refresh=world.getTime()+20;
            if(!inside()){ fail(); return null; }
            int previousStage=objectiveStage;
            var updated=target();
            if(updated==null){ fail(); return null; }
            if(previousStage!=objectiveStage || updated.getSquaredDistance(destination)>9){
                destination=updated;
                begin(current);
                if(failed)return null;
            }
        }
        if (mission!=null && mission.phase!=FacilityReactorFight.Phase.BREACH) {
            if (mission.phase==FacilityReactorFight.Phase.ESCAPED) {
                budget.release(request); done=true;
            } else fail();
            return null;
        }
        if (path.isEmpty()) {
            search();
            if (path.isEmpty()) return null;
        }
        // A roof can be rebuilt far above the traversed cells. Re-check the
        // selected column while travelling, including a sky fallback during a breach.
        if(skyExit!=null && world.getTime()>=checkSkyAt){
            checkSkyAt=world.getTime()+10;
            if(!outside(skyExit)){reroute(current);return null;}
        }
        // A 0.75-wide helper needs to round a one-cell turn with less than
        // 0.125 of cross-axis error. Otherwise it can cut into the inner wall.
        while (!path.isEmpty()) {
            var hop=path.getFirst();
            var door=hop.door();
            if (current.squaredDistanceTo(hop.at()) >= (door==null?.011:.0004)) break;
            if (door!=null) {
                var state=woodenDoor(door.lower());
                if (state==door.state().with(Properties.OPEN,false)) {
                    if (!mayOpen(door.lower()) || ++waitingTicks>100) {
                        denied.add(door.lower());
                        reroute(current);
                    } else waiting=door;
                    return null;
                }
                // A stale gate, replaced door or unloaded cell must never count
                // as a successful activation.
                if (state!=door.state().with(Properties.OPEN,true) || !clear(door.approach(),door.departure(),true)) {
                    reroute(current);
                    return null;
                }
                waiting=null;
                waitingTicks=0;
            }
            path.removeFirst();
            if(passed.size()==16)passed.removeFirst();
            passed.addLast(hop.at());
        }
        if (path.isEmpty()) {
            if(skyExit!=null && (!outside(skyExit) || !clear(waypoint(skyExit),waypoint(skyExit),true))){
                reroute(current);
                return null;
            }
            // The objective may advance during the last hop. Never announce arrival
            // behind a new wall, across a moving deck or at a removed station.
            if(gate!=null){
                int previousStage=objectiveStage;
                var updated=inside()?target():null;
                if(updated==null){fail();return null;}
                destination=updated;
                var feet=BlockPos.ofFloored(current);
                if(previousStage!=objectiveStage || !visibleApproach(feet) || !clear(current,current,true)){
                    reroute(current);
                    return null;
                }
            }
            done=true;
            return null;
        }
        var target=path.getFirst().at();
        double distance=current.squaredDistanceTo(target);
        if (target!=step || distance<best-.002) {
            step=target;
            best=distance;
            stalled=0;
        } else stalled++;
        // Recheck the next step against opened doors, moving hulls and unloaded cubes.
        // A closing panel or moving deck can intersect the pilot's headroom
        // between two free endpoints even when the small guide itself still fits.
        var from=passed.isEmpty()?target:passed.getLast();
        if (distance>6.25 || stalled>40 || !clear(current,target,false) || !clear(from,target,true)) {
            reroute(current);
            return null;
        }
        return target;
    }

    // Collision shapes can read neighbouring cells, including at cube boundaries.
    private boolean loadedHalo(Box box) {
        Box halo=box.expand(1);
        for (int x=MathHelper.floor(halo.minX)>>4;x<=MathHelper.floor(halo.maxX)>>4;x++)
            for (int y=MathHelper.floor(halo.minY)>>4;y<=MathHelper.floor(halo.maxY)>>4;y++)
                for (int z=MathHelper.floor(halo.minZ)>>4;z<=MathHelper.floor(halo.maxZ)>>4;z++)
                    if (!CubicAvailability.available(world,new D6ChunkPos(x,y,z))) return false;
        return true;
    }

    private boolean clear(Vec3d a,Vec3d b,boolean passenger) {
        return clear(a,b,passenger,null);
    }

    private boolean clear(Vec3d a,Vec3d b,boolean passenger,Box closedPanel) {
        double width=passenger?Math.max(.75,owner.getWidth()):.75;
        double height=passenger?Math.max(1.8,owner.getHeight()):.65;
        double lift=passenger?.5:0;
        var centre=a.add(0,height*.5-lift,0);
        var box=Box.of(centre,width,height,width).stretch(b.subtract(a)).contract(1e-6);
        if (box.minY<world.getBottomY() || box.maxY>world.getTopY() || !world.getWorldBorder().contains(box)) return false;
        if(!loadedHalo(box))return false;
        // Planning may discount exactly the two closed wooden slabs. Neither
        // live movement nor the final check after activation uses this exception.
        for (var hit:world.getBlockCollisions(owner,box)) {
            if (closedPanel==null) return false;
            Box bounds=hit.getBoundingBox();
            if (!bounds.equals(closedPanel) && !bounds.equals(closedPanel.offset(0,1,0))) return false;
        }
        return !world.containsFluid(box) && freeOfHulls(box);
    }

    private boolean freeOfHulls(Box box) {
        var bodies=BodySpatialIndex.query(world,box);
        if (bodies.size()>32) return false;
        if (!bodies.isEmpty()) {
            var hull=OrientedBox.axisAligned(new BodyBounds(new Vec3(box.minX,box.minY,box.minZ),
                    new Vec3(box.maxX,box.maxY,box.maxZ)));
            for (var body:bodies) if (body.collisionQuery().hasContact(hull,0)) return false;
        }
        return true;
    }
}
