package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.*;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import net.minecraft.server.world.*;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.BlockPos;
import java.lang.reflect.*;
import java.util.*;

/** Server-owned leases for the whole moving hull and its empty interior. Requests are
 * asynchronous and bounded per tick. Missing data still pauses the existing D6 simulation.
 * No per-block rigid bodies, player teleport anchors or force-loaded save flags. */
public final class BodyVolumeLeases {
    private record Owner(UUID body,long column){}
    private static final ChunkTicketType<UUID> TICKET=ChunkTicketType.create("drmd_body_volume",Comparator.<UUID>naturalOrder());
    private static final int REQUESTS_PER_TICK=16;
    private static final class Lease {
        final Map<Long,BodyVolumePlan.Column> columns=new HashMap<>();
        BodyBounds planned;long revision=-1;
        List<BodyVolumePlan.Column> wanted=List.of();
    }
    private static final class State {final Map<UUID,Lease> leases=new HashMap<>();int cursor;}
    // Values contain only numeric plans/UUIDs. They do not retain the weak world key.
    private static final Map<ServerWorld,State> WORLDS=new WeakHashMap<>();
    private static boolean nativeFailed;
    private static Method nativeLevel,tracker,view,priorityView,update,remove;
    private BodyVolumeLeases(){}
    public static void register() {
        ServerTickEvents.START_WORLD_TICK.register(BodyVolumeLeases::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var world:server.getWorlds())close(world);});
        ServerWorldEvents.UNLOAD.register((server,world)->close(world));
    }
    public static int heldColumns(ServerWorld world,UUID body) {
        var state=WORLDS.get(world);var lease=state==null?null:state.leases.get(body);return lease==null?0:lease.columns.size();
    }
    public static List<BodyVolumePlan.Column> heldPlan(ServerWorld world,UUID body) {
        var state=WORLDS.get(world);var lease=state==null?null:state.leases.get(body);return lease==null?List.of():List.copyOf(lease.columns.values());
    }
    private static void tick(ServerWorld world) {
        var bodies=BodySpatialIndex.loaded(world);
        var registry=BodyJointRegistry.get(world);
        // A saved, unloaded endpoint can still bootstrap a whole joint island.
        if (bodies.isEmpty() && !registry.hasLocations()) {
            if (WORLDS.containsKey(world)) close(world);
            return;
        }
        var loaded=new HashMap<UUID,BlockBodyEntity>();
        var activeIds=new LinkedHashSet<UUID>();var queue=new ArrayDeque<UUID>();
        for(var body:bodies)if(!body.cells().isEmpty()) {
            loaded.put(body.getUuid(),body);double reach=body.radius()+128;
            if(world.getPlayers().stream().anyMatch(p->p.isAlive()&&!p.isSpectator()&&p.getPos().squaredDistanceTo(body.physicsCentre())<=reach*reach)
                ||com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem.needsVolumeInterest(body)) {
                activeIds.add(body.getUuid());queue.addLast(body.getUuid());
            }
        }
        // A fully unloaded island has no live body to seed the graph. Query numeric saved
        // bounds through the spatial index; never scan chunks or instantiate a substitute.
        if (registry.hasLocations()) for(var p:world.getPlayers())if(p.isAlive()&&!p.isSpectator()) {
            var at=new Vec3(p.getX(),p.getY(),p.getZ());var reach=new Vec3(128,128,128);
            for(var id:registry.locationsNear(new BodyBounds(at.minus(reach),at.plus(reach))))if(!loaded.containsKey(id)) {
                var bounds=registry.lastBounds(id).orElseThrow();
                double dx=Math.max(0,Math.max(bounds.min().x()-at.x(),at.x()-bounds.max().x()));
                double dy=Math.max(0,Math.max(bounds.min().y()-at.y(),at.y()-bounds.max().y()));
                double dz=Math.max(0,Math.max(bounds.min().z()-at.z(),at.z()-bounds.max().z()));
                if(dx*dx+dy*dy+dz*dz<=128*128&&activeIds.add(id))queue.addLast(id);
            }
        }
        // Occupancy belongs to an entire constraint island. Include unloaded endpoints:
        // their saved real volumes bootstrap normal world loading without NBT clones.
        while(!queue.isEmpty())for(var link:registry.forBody(queue.removeFirst()))if(registry.active(link.id(),world.getTime()))
            for(var id:List.of(link.a().body(),link.b().body()))if(activeIds.add(id))queue.addLast(id);
        record Request(UUID id,BodyBounds bounds,long revision){}
        var active=new ArrayList<Request>();
        for(var id:activeIds) {
            var body=loaded.get(id);var bounds=body==null?registry.lastBounds(id).orElse(null):registry.loadingBounds(body);
            if(bounds!=null)active.add(new Request(id,bounds,body==null?-1:body.shapeRevision()));
        }
        State state=WORLDS.get(world);
        if(active.isEmpty()){if(state!=null)close(world);return;}
        if(state==null){state=new State();WORLDS.put(world,state);}
        var ids=new HashSet<UUID>();for(var body:active)ids.add(body.id());
        for(var id:List.copyOf(state.leases.keySet()))if(!ids.contains(id))release(world,id);
        int budget=REQUESTS_PER_TICK,start=Math.floorMod(state.cursor++,active.size());
        for(int n=0;n<active.size();n++) {
            var body=active.get((start+n)%active.size());var lease=state.leases.computeIfAbsent(body.id(),id->new Lease());
            BodyBounds bounds=body.bounds();
            // Round-trip cache tolerance is protected by the two-block planning halo. This
            // avoids rebuilding hundreds of plans for sub-millimetre contact reactions.
            if(lease.planned==null||lease.revision!=body.revision()||!near(lease.planned,bounds)) {
                lease.wanted=BodyVolumePlan.columns(bounds,world.getBottomY(),world.getTopY());lease.planned=bounds;lease.revision=body.revision();
                // A held column can become obsolete only when this plan changes.
                if (!lease.columns.isEmpty()) {
                    var desired=new HashSet<Long>();
                    for (var column:lease.wanted) desired.add(column.key());
                    for (var key:List.copyOf(lease.columns.keySet()))
                        if (!desired.contains(key)) drop(world,body.id(),lease,lease.columns.get(key));
                }
            }
            // Keep retrying partial plans and changes of height inside retained X/Z columns.
            for(var column:lease.wanted) {
                if(column.equals(lease.columns.get(column.key())))continue;
                if(budget==0)break;
                if(hold(world,body.id(),column)) {lease.columns.put(column.key(),column);budget--;}
            }
        }
    }
    private static boolean near(BodyBounds a,BodyBounds b){return a.min().minus(b.min()).lengthSquared()<.25&&a.max().minus(b.max()).lengthSquared()<.25;}
    private static boolean hold(ServerWorld world,UUID body,BodyVolumePlan.Column column) {
        var backend=CubicAvailability.backend(world);if(backend==CubicAvailability.Backend.UNSUPPORTED)return false;
        var min=new BlockPos(column.x()*16,column.minY()*16,column.z()*16);
        var max=new BlockPos(column.x()*16+15,column.maxY()*16+15,column.z()*16+15);
        if(!world.getWorldBorder().contains(min)||!world.getWorldBorder().contains(max)
            ||!min.equals(BlockPos.fromLong(min.asLong()))||!max.equals(BlockPos.fromLong(max.asLong())))return false;
        if(backend==CubicAvailability.Backend.NATIVE_CUBIC&&!nativeUpdate(world,new Owner(body,column.key()),column))return false;
        // Level31 (radius2) also keeps the pivot's entity ticking when a rider is at the
        // opposite end of a large hull. Cubic data itself belongs to the native XYZ tracker.
        world.getChunkManager().addTicket(TICKET,new ChunkPos(column.x(),column.z()),2,body);return true;
    }
    private static void drop(ServerWorld world,UUID body,Lease lease,BodyVolumePlan.Column column) {
        world.getChunkManager().removeTicket(TICKET,new ChunkPos(column.x(),column.z()),2,body);
        if(CubicAvailability.backend(world)==CubicAvailability.Backend.NATIVE_CUBIC)nativeRemove(world,new Owner(body,column.key()));
        lease.columns.remove(column.key());
    }
    public static void release(ServerWorld world,UUID body) {
        State state=WORLDS.get(world);if(state==null)return;var lease=state.leases.remove(body);if(lease==null)return;
        for(var column:List.copyOf(lease.columns.values()))drop(world,body,lease,column);
    }
    private static void close(ServerWorld world) {
        var state=WORLDS.get(world);if(state==null)return;for(var id:List.copyOf(state.leases.keySet()))release(world,id);WORLDS.remove(world);
    }
    private static Object nativeTracker(ServerWorld world)throws ReflectiveOperationException {
        if(nativeLevel==null) {
            nativeLevel=Class.forName("dev.fallingcloud.bettercubicchunks.server.ICubicServerLevel").getMethod("bcc$cubic");
            tracker=Class.forName("dev.fallingcloud.bettercubicchunks.server.CubicServerLevel").getMethod("tracker");
            var type=Class.forName("dev.fallingcloud.bettercubicchunks.server.tracking.CubeTrackingView");
            view=type.getMethod("of",int.class,int.class,int.class,int.class,int.class,int.class,int.class);
            // The optional eighth argument gives a second Y at the closest priority.
            // Older BCC versions can still serve the original bounded range.
            try {
                priorityView=type.getMethod("of",int.class,int.class,int.class,int.class,int.class,int.class,int.class,int.class);
            } catch (NoSuchMethodException legacy) { priorityView=null; }
            var index=Class.forName("dev.fallingcloud.bettercubicchunks.server.tracking.CubeViewTracker");
            update=index.getMethod("update",Object.class,type);remove=index.getMethod("remove",Object.class);
        }
        Object level=nativeLevel.invoke(world);return level==null?null:tracker.invoke(level);
    }
    /** Shared native XYZ interest bridge. The caller owns its independently bounded plan/tickets. */
    public static boolean requestNativeInterest(ServerWorld world,Object owner,BodyVolumePlan.Column column) {
        return requestNativeInterest(world,owner,column,column.centerY());
    }
    /** priorityY changes scheduling inside a held range, never its extent. */
    public static boolean requestNativeInterest(ServerWorld world,Object owner,BodyVolumePlan.Column column,int priorityY) {
        Objects.requireNonNull(owner);Objects.requireNonNull(column);
        if(priorityY<column.minY()||priorityY>column.maxY())throw new IllegalArgumentException("Priority outside column");
        if(!world.getServer().isOnThread()||CubicAvailability.backend(world)!=CubicAvailability.Backend.NATIVE_CUBIC)return false;
        boolean held=nativeUpdate(world,owner,column,priorityY);
        if(!held)releaseNativeInterest(world,owner); // An invoked tracker may fail after partial admission.
        return held;
    }
    /** Best-effort release also works after an update error has closed new native admission. */
    public static void releaseNativeInterest(ServerWorld world,Object owner) {
        if(!world.getServer().isOnThread())throw new IllegalStateException("Native interest is server-thread owned");
        if(nativeLevel==null||tracker==null||remove==null||!nativeLevel.getDeclaringClass().isInstance(world))return;
        try{Object level=nativeLevel.invoke(world);if(level!=null){Object index=tracker.invoke(level);if(index!=null)remove.invoke(index,owner);}}
        catch(ReflectiveOperationException|LinkageError failure){fail(failure);}
    }
    private static boolean nativeUpdate(ServerWorld world,Object owner,BodyVolumePlan.Column column) {
        return nativeUpdate(world,owner,column,column.centerY());
    }
    private static boolean nativeUpdate(ServerWorld world,Object owner,BodyVolumePlan.Column column,int priorityY) {
        if(nativeFailed)return false;
        try {
            Object index=nativeTracker(world);
            if(index==null)return false;
            // Exact one-column XYZ view, including all interior cube Ys. Unlike a radius
            // around the pivot, this does not hold a huge sphere of unrelated terrain.
            Object range=priorityView!=null && priorityY!=column.centerY()
                ? priorityView.invoke(null,column.x(),column.centerY(),column.z(),0,column.radiusY(),column.minY(),column.maxY(),priorityY)
                : view.invoke(null,column.x(),column.centerY(),column.z(),0,column.radiusY(),column.minY(),column.maxY());
            update.invoke(index,owner,range);return true;
        }catch(ReflectiveOperationException|LinkageError e){fail(e);return false;}
    }
    private static void nativeRemove(ServerWorld world,Owner owner) {
        if(nativeFailed)return;
        try{Object index=nativeTracker(world);if(index!=null)remove.invoke(index,owner);}catch(ReflectiveOperationException|LinkageError e){fail(e);}
    }
    private static void fail(Throwable e){if(!nativeFailed)DescentMod.LOGGER.error("[drmd body volume] native XYZ lease API unavailable; hulls remain safely paused",e);nativeFailed=true;}
}
