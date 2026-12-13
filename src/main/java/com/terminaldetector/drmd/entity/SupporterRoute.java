package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.ai.RouteWorkBudget;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.dungeon.FacilityReactorFight;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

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

    private record Node(BlockPos pos,Node parent,int distance,int score,int order) {}
    private final ServerWorld world;
    private final ServerPlayerEntity owner;
    private final RouteWorkBudget budget;
    private final UUID request=UUID.randomUUID();
    private final PriorityQueue<Node> open=new PriorityQueue<>(Comparator.comparingInt(Node::score).thenComparingInt(Node::order));
    private final HashSet<BlockPos> visited=new HashSet<>();
    private final HashMap<BlockPos,Integer> trail=new HashMap<>();
    private final ArrayDeque<Vec3d> path=new ArrayDeque<>();
    private final long deadline;
    private BlockPos origin;
    private FacilityReactorFight.Facility mission;
    private Node sky, back;
    private int pops, order, backIndex=Integer.MAX_VALUE, retries;
    private boolean done, failed, trailOnly;
    private Vec3d step;
    private int stalled;
    private double best;

    public SupporterRoute(ServerWorld world,Vec3d start,ServerPlayerEntity owner) {
        this.world=world;
        this.owner=owner;
        deadline=world.getTime()+600;
        budget=BUDGETS.computeIfAbsent(world,w->new RouteWorkBudget(12,48,12));
        if (!valid(start)) { failed=true; return; }
        remember(owner);
        int index=0;
        for (var p:TRAILS.get(owner).steps) {
            if (p.getSquaredDistance(owner.getBlockPos())>=36) trail.putIfAbsent(p,index);
            index++;
        }
        begin(start);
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
        path.clear(); visited.clear(); open.clear();
        sky=back=null;
        backIndex=Integer.MAX_VALUE;
        pops=order=0;
        trailOnly=false;
        step=null;
        origin=null;
        var base=BlockPos.ofFloored(start);
        for (var p:new BlockPos[]{base,base.down(),base.up()}) {
            var centre=waypoint(p);
            if (clear(start,centre,false) && clear(centre,centre,true)) { origin=p; break; }
        }
        if (origin==null || !budget.begin(request,world.getTime())) { fail(); return; }
        mission=null;
        int checked=0;
        for (var f:FacilityReactorFight.all()) {
            if (++checked>256) break;
            if (f.phase!=FacilityReactorFight.Phase.BREACH || f.exit==null
                    || !world.getRegistryKey().getValue().equals(f.dim) || !inRange(f.exit)) continue;
            if (mission==null || origin.getSquaredDistance(f.exit)<origin.getSquaredDistance(mission.exit)) mission=f;
        }
        add(origin,null);
    }

    private boolean inRange(BlockPos p) {
        return Math.abs(origin.getX()-p.getX())<=RANGE && Math.abs(origin.getY()-p.getY())<=RANGE
                && Math.abs(origin.getZ()-p.getZ())<=RANGE;
    }

    private void add(BlockPos p, Node previous) {
        int distance=previous==null?0:previous.distance()+1;
        // A mission has a known direction. For a cave the exit can be on any
        // face: prefer rising corridors, still explore horizontal forks and dips.
        int estimate=mission==null ? origin.getY()-p.getY() : 2*p.getManhattanDistance(mission.exit);
        visited.add(p);
        open.add(new Node(p,previous,distance,distance+estimate,order++));
    }

    private void fail() { failed=true; budget.release(request); }

    private boolean outside(BlockPos p) {
        if (!world.getDimension().hasSkyLight() || world.getDimension().hasCeiling()) return false;
        var column=CubicAvailability.fullColumnAt(world,new D6ChunkPos(p.getX()>>4,p.getY()>>4,p.getZ()>>4));
        return column!=null && column.sampleHeightmap(Heightmap.Type.WORLD_SURFACE,p.getX(),p.getZ()) < p.getY()
                && world.isSkyVisible(p);
    }

    private void finish(Node node,boolean retracing) {
        budget.release(request);
        open.clear(); visited.clear();
        trailOnly=retracing;
        for (var n=node;n!=null;n=n.parent()) path.addFirst(waypoint(n.pos()));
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
            if (sky==null && outside(p)) {
                if (mission==null) { finish(n,false); return; }
                sky=n;
            }
            Integer i=trail.get(p);
            if (i!=null && i<backIndex) { backIndex=i; back=n; }
            for (var direction:AXES) {
                if (visited.size()>=MAX_NODES) break;
                var next=p.offset(direction);
                if (inRange(next) && !visited.contains(next) && clear(waypoint(p),waypoint(next),true)) add(next,n);
            }
        }
        if (open.isEmpty() || pops>=MAX_POPS) {
            if (sky!=null) finish(sky,false);
            else if (back!=null) finish(back,true);
            else fail();
        }
    }

    /** null means searching, complete or unavailable. The caller owns propulsion. */
    public Vec3d next(Vec3d current) {
        if (done || failed) return null;
        if (!valid(current)) { fail(); return null; }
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
        // A 0.75-wide helper needs to round a one-cell turn with less than
        // 0.125 of cross-axis error. Otherwise it can cut into the inner wall.
        while (!path.isEmpty() && current.squaredDistanceTo(path.getFirst())<.011) path.removeFirst();
        if (path.isEmpty()) { done=true; return null; }
        var target=path.getFirst();
        double distance=current.squaredDistanceTo(target);
        if (target!=step || distance<best-.002) {
            step=target;
            best=distance;
            stalled=0;
        } else stalled++;
        // Recheck the next step against opened doors, moving hulls and unloaded cubes.
        if (distance>6.25 || stalled>40 || !clear(current,target,false) || !clear(target,target,true)) {
            if (++retries>2) fail();
            else begin(current);
            return null;
        }
        return target;
    }

    private boolean clear(Vec3d a,Vec3d b,boolean passenger) {
        double width=passenger?Math.max(.75,owner.getWidth()):.75;
        double height=passenger?Math.max(1.8,owner.getHeight()):.65;
        double lift=passenger?.5:0;
        var centre=a.add(0,height*.5-lift,0);
        var box=Box.of(centre,width,height,width).stretch(b.subtract(a)).contract(1e-6);
        if (box.minY<world.getBottomY() || box.maxY>world.getTopY() || !world.getWorldBorder().contains(box)) return false;
        // Collision shapes can read neighbours. No world query precedes the complete halo check.
        Box halo=box.expand(1);
        for (int x=MathHelper.floor(halo.minX)>>4;x<=MathHelper.floor(halo.maxX)>>4;x++)
            for (int y=MathHelper.floor(halo.minY)>>4;y<=MathHelper.floor(halo.maxY)>>4;y++)
                for (int z=MathHelper.floor(halo.minZ)>>4;z<=MathHelper.floor(halo.maxZ)>>4;z++)
                    if (!CubicAvailability.available(world,new D6ChunkPos(x,y,z))) return false;
        if (world.getBlockCollisions(owner,box).iterator().hasNext() || world.containsFluid(box)) return false;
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
