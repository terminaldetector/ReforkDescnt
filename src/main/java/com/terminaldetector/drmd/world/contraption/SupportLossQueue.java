package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import java.util.*;
import static com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse.*;

/** Server-thread support graph for committed edits. A pending frontier never holds a world or chunk ticket. */
public final class SupportLossQueue {
    private static final int MAX_SEEDS = 16384, MAX_SECTION = BlockBodyEntity.MAX_BLOCKS, VISITS = 384, TRANSFERS = 2;
    private static final Direction[] FACES = {Direction.UP, Direction.NORTH, Direction.SOUTH,
            Direction.EAST, Direction.WEST, Direction.DOWN};
    private static final Map<ServerWorld,SupportLossQueue> STATES = new WeakHashMap<>();
    private final LinkedHashSet<BlockPos> seeds = new LinkedHashSet<>();
    private final LinkedHashMap<BlockPos,Long> later = new LinkedHashMap<>();
    private Search active;
    private Set<BlockPos> transferring = Set.of();

    private SupportLossQueue() {}

    public static void changed(ServerWorld world, BlockPos pos) {
        var queue = STATES.get(world);
        if (queue != null && queue.active != null && queue.active.observed.containsKey(pos)) {
            queue.seeds.add(queue.active.seed);
            queue.active = null;
        }
    }

    public static void removed(ServerWorld world, BlockPos pos, BlockState previous) {
        var existing = STATES.get(world);
        if (existing != null && existing.transferring.contains(pos)) return;
        changed(world, pos);
        if (empty(previous) || !PhysicsProfileState.expanded(world)) return;
        var queue = STATES.computeIfAbsent(world, ignored -> new SupportLossQueue());
        for (var face : FACES) {
            if (queue.seeds.size() + queue.later.size() >= MAX_SEEDS) break;
            queue.seeds.add(pos.offset(face));
        }
    }

    public static void tick(ServerWorld world) {
        var queue = STATES.get(world);
        if (queue == null) return;
        boolean enabled = PhysicsProfileState.expanded(world);
        if (enabled) queue.drain(world);
        if (!enabled || queue.active == null && queue.seeds.isEmpty() && queue.later.isEmpty()) STATES.remove(world);
    }

    private enum Result { PENDING, ATTACHED, UNKNOWN, FREE }

    private static final class Search {
        final BlockPos seed;
        final ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
        final Map<BlockPos,BlockState> observed = new HashMap<>();
        final LinkedHashMap<BlockPos,BlockState> material = new LinkedHashMap<>();
        final Contacts contacts = new Contacts();
        int x0, y0, z0, x1, y1, z1;
        boolean timberOnly = true;
        Search(BlockPos seed) {
            this.seed = seed;
            x0 = x1 = seed.getX(); y0 = y1 = seed.getY(); z0 = z1 = seed.getZ();
            frontier.add(seed);
        }

        boolean add(BlockPos pos, BlockState state) {
            x0 = Math.min(x0,pos.getX()); x1 = Math.max(x1,pos.getX());
            y0 = Math.min(y0,pos.getY()); y1 = Math.max(y1,pos.getY());
            z0 = Math.min(z0,pos.getZ()); z1 = Math.max(z1,pos.getZ());
            int edge = BlockBodyEntity.MAX_ASSEMBLY_EDGE;
            if (material.size() >= MAX_SECTION || x1-x0 >= edge || y1-y0 >= edge || z1-z0 >= edge) return false;
            material.put(pos, state);
            timberOnly &= state.isIn(BlockTags.LOGS);
            return true;
        }

        BlockState sample(WorldAccess access, BlockPos pos) {
            var known = observed.get(pos);
            if (known != null) return known;
            var state = access.readIfLoaded(pos).orElse(null);
            if (state != null) observed.put(pos, state);
            return state;
        }

        Result step(WorldAccess access, Set<BlockPos> supported) {
            var from = frontier.removeFirst();
            var state = sample(access, from);
            if (state == null) return Result.UNKNOWN;
            if (material.isEmpty() && (!inert(state) || !add(from, state))) return Result.ATTACHED;
            for (var dir : FACES) {
                var to = from.offset(dir);
                if (material.containsKey(to)) continue;
                var other = sample(access, to);
                if (other == null) return Result.UNKNOWN;
                if (empty(other) || !contacts.touching(state, other, dir.getOffsetX(), dir.getOffsetY(), dir.getOffsetZ())) continue;
                if (supported.contains(to) || !inert(other) || !add(to, other)) return Result.ATTACHED;
                // Follow the substrate down first. A stone cell alone never proves support.
                if ((dir == Direction.DOWN || dir == Direction.WEST) && naturalFoundation(other)) frontier.addFirst(to);
                else frontier.addLast(to);
            }
            return frontier.isEmpty() ? Result.FREE : Result.PENDING;
        }

    }

    private void drain(ServerWorld world) {
        long now = world.getTime();
        for (int i = 0; i < 64 && !later.isEmpty(); i++) {
            var entry = later.firstEntry();
            if (entry.getValue() > now) break;
            seeds.add(later.pollFirstEntry().getKey());
        }
        var access = WorldAccess.of(world);
        var supported = new HashSet<BlockPos>();
        int bodies = 0;
        for (int i = 0; i < VISITS && bodies < TRANSFERS; i++) {
            if (active == null) {
                if (seeds.isEmpty()) break;
                active = new Search(seeds.removeFirst());
            }
            var job = active;
            var result = job.step(access, supported);
            if (result == Result.PENDING) continue;
            active = null;
            for (var p : job.material.keySet()) {
                seeds.remove(p);
                later.remove(p);
            }
            if (result == Result.UNKNOWN) {
                if (later.size() < MAX_SEEDS / 4) later.putIfAbsent(job.seed, now + 40);
                continue;
            }
            if (result == Result.ATTACHED) {
                supported.addAll(job.material.keySet());
                continue;
            }
            var first = job.material.firstEntry().getKey();
            if (BodySpatialIndex.query(world,new Box(first).expand(32)).stream()
                    .filter(BlockBodyEntity::physicsGravity).limit(MAX_NEARBY).count() >= MAX_NEARBY) {
                later.putIfAbsent(first, now + 40);
                continue;
            }
            if (job.timberOnly && job.material.size() <= 384)
                StructureCollapse.addCanopy(world, new BlockPos(job.x0, job.y0 - 1, job.z0), job.material);
            if (job.material.keySet().stream().anyMatch(p -> !WorldEditSafety.permitsNaturalDebris(world,p))) continue;
            var section = job.material;
            if (section.keySet().stream().anyMatch(p -> !WorldEditSafety.mayChange(world,p,null))) {
                later.putIfAbsent(first, now + 40);
                continue;
            }
            transferring = section.keySet();
            try {
                var body = BlockBodyEntity.assembleSelection(world, section);
                body.setPhysicsGravity(true);
                bodies++;
                // A connected building is one rigid body until a real cut divides it.
                // Never put simultaneous artificial seams through a resting contact manifold.
                if (section.size() > VISITS) break;
            } catch (IllegalArgumentException | IllegalStateException failure) {
                if (!section.entrySet().stream().allMatch(e ->
                        access.readIfLoaded(e.getKey()).filter(e.getValue()::equals).isPresent())) throw failure;
            } finally {
                transferring = Set.of();
            }
        }
    }
}
