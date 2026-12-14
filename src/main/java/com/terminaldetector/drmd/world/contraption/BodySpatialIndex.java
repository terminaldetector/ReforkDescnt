package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.collision.*;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.Predicate;

/** World-owned full-volume hull broadphase. No chunk reads, entity scans or client class loading.
 * Weak world keys AND weak body references prevent the static registry from retaining a closed world.
 * A world's tree is used only on that world's simulation/render thread. */
public final class BodySpatialIndex {
    private static final class State {
        final AabbTree<Integer> tree=new AabbTree<>();
        final Map<Integer,WeakReference<BlockBodyEntity>> bodies=new HashMap<>();
        final Map<java.util.UUID,WeakReference<BlockBodyEntity>> uuids=new HashMap<>();
        // Many simulation phases need the same ordered identities. This must not
        // be a strong reference: body -> world would keep a weak world key alive.
        WeakReference<List<BlockBodyEntity>> ordered;
    }
    private static final Map<World,State> WORLDS=Collections.synchronizedMap(new WeakHashMap<>());
    private BodySpatialIndex(){}
    public static void registerServer() {
        ServerWorldEvents.UNLOAD.register((server,world)->close(world));
    }
    public static void track(BlockBodyEntity body) {
        if(body.isRemoved())return;
        State s=WORLDS.computeIfAbsent(body.getWorld(),w->new State());
        var ref = new WeakReference<>(body);
        var old = s.bodies.put(body.getId(),ref);
        var previous = old == null ? null : old.get();
        if (previous != null && previous != body) s.uuids.remove(previous.getUuid(),old);
        s.uuids.put(body.getUuid(),ref);
        s.ordered = null;
        update(body);
    }
    public static void untrack(BlockBodyEntity body) {
        State s=WORLDS.get(body.getWorld());if(s==null)return;
        var identity=s.uuids.get(body.getUuid());if(identity!=null&&identity.get()==body)s.uuids.remove(body.getUuid());
        var ref=s.bodies.get(body.getId());
        if(ref!=null&&ref.get()==body){s.ordered=null;s.bodies.remove(body.getId());s.tree.remove(body.getId());
            if(body.getWorld() instanceof net.minecraft.server.world.ServerWorld world) {
                BodyVolumeLeases.release(world,body.getUuid());
                var reason=body.getRemovalReason();if(reason!=null&&(reason.shouldDestroy()||reason==Entity.RemovalReason.CHANGED_DIMENSION))BodyJointRegistry.get(world).removeBody(body.getUuid());
            }}
    }
    /** Loaded physical identity, independent of vanilla pivot-section visibility. */
    public static Optional<BlockBodyEntity> find(World world,int id) {
        State state=WORLDS.get(world);var ref=state==null?null:state.bodies.get(id);var body=ref==null?null:ref.get();
        return body!=null&&!body.isRemoved()&&body.getWorld()==world?Optional.of(body):Optional.empty();
    }
    /** Exact loaded identity without relying on native vanilla pivot visibility or scanning all ships. */
    public static Optional<BlockBodyEntity> find(World world,java.util.UUID uuid) {
        State state=WORLDS.get(world);var ref=state==null?null:state.uuids.get(uuid);var body=ref==null?null:ref.get();
        return body!=null&&!body.isRemoved()&&body.getWorld()==world&&body.getUuid().equals(uuid)
            &&find(world,body.getId()).orElse(null)==body?Optional.of(body):Optional.empty();
    }
    public static List<BlockBodyEntity> loaded(World world) {
        State state = WORLDS.get(world);
        if (state == null || state.bodies.isEmpty()) return List.of();
        var ordered = state.ordered == null ? null : state.ordered.get();
        if (ordered != null) {
            // Entity removal can call other handlers before the RETURN hook
            // removes its leaf. Never expose a departed hull in that window.
            boolean valid = true;
            for (int i = 0; i < ordered.size(); i++) {
                var body = ordered.get(i);
                if (body.isRemoved() || body.getWorld() != world) { valid = false; break; }
            }
            if (valid) return ordered;
        }
        var result = new ArrayList<BlockBodyEntity>(state.bodies.size());
        for (var ref : state.bodies.values()) {
            var body = ref.get();
            if (body != null && !body.isRemoved() && body.getWorld() == world) result.add(body);
        }
        result.sort(Comparator.comparingInt(Entity::getId));
        var snapshot = List.copyOf(result);
        state.ordered = result.size() == state.bodies.size() ? new WeakReference<>(snapshot) : null;
        return snapshot;
    }
    /** Does not enroll unspawned NBT clones or partially constructed entities. */
    public static void update(BlockBodyEntity body) {
        State s=WORLDS.get(body.getWorld());if(s==null)return;
        var ref=s.bodies.get(body.getId());if(ref==null||ref.get()!=body)return;
        if(body.isRemoved()){untrack(body);return;}
        var bounds=body.spatialBounds();
        if(bounds.isPresent())s.tree.update(body.getId(),bounds.get());else s.tree.remove(body.getId());
    }
    public static List<BlockBodyEntity> query(World world,Box area) {
        State s=WORLDS.get(world);if(s==null||s.tree.size()==0)return List.of();
        return query(world,s,bounds(area));
    }
    /** Same broadphase as querying the stretched, expanded box, with allocation-free root rejection. */
    public static List<BlockBodyEntity> querySwept(World world, Box area, Vec3d motion, double margin) {
        State state = WORLDS.get(world);
        if (state == null || state.tree.size() == 0) return List.of();
        double minX = area.minX + Math.min(0, motion.x) - margin;
        double minY = area.minY + Math.min(0, motion.y) - margin;
        double minZ = area.minZ + Math.min(0, motion.z) - margin;
        double maxX = area.maxX + Math.max(0, motion.x) + margin;
        double maxY = area.maxY + Math.max(0, motion.y) + margin;
        double maxZ = area.maxZ + Math.max(0, motion.z) + margin;
        if (maxX == minX) maxX = Math.nextUp(maxX);
        if (maxY == minY) maxY = Math.nextUp(maxY);
        if (maxZ == minZ) maxZ = Math.nextUp(maxZ);
        // Leave unusual/inverted bounds to the regular box conversion and validation.
        if (!(Double.isFinite(maxX - minX) && Double.isFinite(maxY - minY) && Double.isFinite(maxZ - minZ))
                || margin < 0) {
            return query(world, state, bounds(area.stretch(motion).expand(margin)));
        }
        if (!state.tree.mayIntersectRoot(minX, minY, minZ, maxX, maxY, maxZ)) return List.of();
        return query(world, state, new BodyBounds(new Vec3(minX, minY, minZ), new Vec3(maxX, maxY, maxZ)));
    }
    private static List<BlockBodyEntity> query(World world,State s,BodyBounds bounds) {
        var ids=s.tree.query(bounds).values();
        if(ids.isEmpty())return List.of();
        var found=new ArrayList<BlockBodyEntity>(ids.size());
        for(int id:ids) {
            var ref=s.bodies.get(id);var body=ref==null?null:ref.get();
            if(body==null||body.isRemoved()||body.getWorld()!=world){s.ordered=null;s.bodies.remove(id);s.tree.remove(id);
                if(body!=null){var identity=s.uuids.get(body.getUuid());if(identity!=null&&identity.get()==body)s.uuids.remove(body.getUuid());}}
            else found.add(body);
        }
        found.sort(Comparator.comparingInt(Entity::getId));return List.copyOf(found);
    }
    /** Keep vanilla behavior for ordinary entities, substitute this index only for BlockBody. */
    public static List<Entity> otherEntities(World world,Entity except,Box area,Predicate<? super Entity> accepted) {
        var found=new ArrayList<>(world.getOtherEntities(except,area,e->!(e instanceof BlockBodyEntity)&&accepted.test(e)));
        for(var body:query(world,area))if(body!=except&&accepted.test(body))found.add(body);
        return found;
    }
    public static void close(World world){WORLDS.remove(world);}
    public static void closeClients(){synchronized(WORLDS){WORLDS.keySet().removeIf(w->w.isClient);}}
    private static BodyBounds bounds(Box b) {
        // Plane/point query boxes are legitimate; the numeric primitive requires positive extents.
        double x=b.maxX==b.minX?Math.nextUp(b.maxX):b.maxX;
        double y=b.maxY==b.minY?Math.nextUp(b.maxY):b.maxY;
        double z=b.maxZ==b.minZ?Math.nextUp(b.maxZ):b.maxZ;
        return new BodyBounds(new Vec3(b.minX,b.minY,b.minZ),new Vec3(x,y,z));
    }
}
