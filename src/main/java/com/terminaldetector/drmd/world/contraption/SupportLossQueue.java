package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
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
    private final SupportOverflow overflow = new SupportOverflow();
    private Search active;
    private Set<BlockPos> transferring = Set.of();

    private SupportLossQueue() {}

    public static void changed(ServerWorld world, BlockPos pos) {
        var queue = STATES.get(world);
        if (queue != null && queue.active != null
                && (queue.active.seed.equals(pos) || queue.active.observed.containsKey(pos))) {
            queue.enqueue(queue.active.seed);
            queue.active = null;
        }
    }

    /** Same palette state can lose a bearing face without invoking the ordinary removal hook.
     * Start at the changed cell too: a bottom cut can release it together with the load. */
    public static void carved(ServerWorld world, BlockPos pos) {
        if (!world.getServer().isOnThread()) return;
        changed(world, pos);
        if (world.restoringBlockSnapshots || !PhysicsProfileState.expanded(world)
                || !Contacts.transferable(world, pos)) return;
        var queue = STATES.computeIfAbsent(world, ignored -> new SupportLossQueue());
        if (queue.transferring.contains(pos)) return;
        queue.enqueue(pos.toImmutable());
        for (var face : FACES) queue.enqueue(pos.offset(face));
    }

    private void enqueue(BlockPos pos) {
        later.remove(pos);
        if (seeds.size() < MAX_SEEDS && overflow.isEmpty()) seeds.add(pos);
        else if (!seeds.contains(pos)) overflow.add(pos);
    }

    private void defer(BlockPos pos, long now) {
        // Dense unavailable edges must neither exhaust the timed map nor lose the edit.
        if (later.size() < MAX_SEEDS) later.putIfAbsent(pos, now + 40);
        else overflow.add(pos);
    }

    public static void removed(ServerWorld world, BlockPos pos, BlockState previous) {
        var existing = STATES.get(world);
        if (existing != null && existing.transferring.contains(pos)) return;
        changed(world, pos);
        if (empty(previous) || !PhysicsProfileState.expanded(world)) return;
        var queue = STATES.computeIfAbsent(world, ignored -> new SupportLossQueue());
        for (var face : FACES) queue.enqueue(pos.offset(face));
    }

    public static void tick(ServerWorld world) {
        var queue = STATES.get(world);
        if (queue == null) return;
        boolean enabled = PhysicsProfileState.expanded(world);
        if (enabled) queue.drain(world);
        if (!enabled || queue.active == null && queue.seeds.isEmpty() && queue.later.isEmpty() && queue.overflow.isEmpty()) STATES.remove(world);
    }

    private enum Result { PENDING, ATTACHED, UNKNOWN, FREE }

    private static final class Search {
        final BlockPos seed;
        // A full cell is a single node. Disconnected portions at the same XYZ may lead
        // to different anchors, or rejoin via a neighbour and then move as one body.
        private record Node(BlockPos pos, CellSnapshot part) {}
        final ArrayDeque<Node> frontier = new ArrayDeque<>();
        final Map<BlockPos,Long> selected = new HashMap<>();
        final long skipSeed;
        final Map<BlockPos,BlockState> observed = new HashMap<>();
        final LinkedHashMap<BlockPos,BlockState> material = new LinkedHashMap<>();
        final Contacts contacts = new Contacts();
        int x0, y0, z0, x1, y1, z1;
        boolean timberOnly = true;
        Search(BlockPos seed, long skipSeed) {
            this.seed = seed;
            this.skipSeed = skipSeed;
            x0 = x1 = seed.getX(); y0 = y1 = seed.getY(); z0 = z1 = seed.getZ();
            frontier.add(new Node(seed, null));
        }

        boolean add(BlockPos pos, BlockState state, CellSnapshot part) {
            if (part != null) selected.merge(pos, part.mask(), (a,b) -> a | b);
            if (material.containsKey(pos)) return true;
            x0 = Math.min(x0,pos.getX()); x1 = Math.max(x1,pos.getX());
            y0 = Math.min(y0,pos.getY()); y1 = Math.max(y1,pos.getY());
            z0 = Math.min(z0,pos.getZ()); z1 = Math.max(z1,pos.getZ());
            int edge = BlockBodyEntity.MAX_ASSEMBLY_EDGE;
            if (material.size() >= MAX_SECTION || x1-x0 >= edge || y1-y0 >= edge || z1-z0 >= edge) return false;
            material.put(pos, state);
            timberOnly &= state.isIn(BlockTags.LOGS);
            return true;
        }

        BlockState sample(ServerWorld world, WorldAccess access, BlockPos pos) {
            var known = observed.get(pos);
            if (known != null) return known;
            // Outside the dimension there can never be a neighbour to retry.
            if (world.isOutOfHeightLimit(pos)) return net.minecraft.block.Blocks.AIR.getDefaultState();
            var state = access.readIfLoaded(pos).orElse(null);
            if (state != null) {
                if (!contacts.observe(world, pos, state)) return null;
                observed.put(pos, state);
            }
            return state;
        }

        Result step(ServerWorld world, WorldAccess access, Set<BlockPos> supported) {
            var node = frontier.removeFirst();
            var from = node.pos;
            var state = sample(world, access, from);
            if (state == null) return Result.UNKNOWN;
            var part = node.part;
            if (material.isEmpty()) {
                if (!contacts.movable(from, state)) return Result.ATTACHED;
                for (var first : contacts.parts(from)) {
                    if (first == null || (first.mask() & skipSeed) == 0) {
                        part = first;
                        break;
                    }
                }
                if (part == null && contacts.occupied(from) != -1L) return Result.ATTACHED;
                if (!add(from, state, part)) return Result.ATTACHED;
            }
            var source = contacts.material(from, state);
            for (var dir : FACES) {
                var to = from.offset(dir);
                if (material.containsKey(to) && !selected.containsKey(to)) continue;
                var other = sample(world, access, to);
                if (other == null) return Result.UNKNOWN;
                if (empty(other)) continue;
                var neighbour = contacts.material(to, other);
                for (var island : contacts.parts(to)) {
                    if (island != null && (selected.getOrDefault(to, 0L) & island.mask()) != 0) continue;
                    if (!contacts.touching(source, part, neighbour, island,
                            dir.getOffsetX(), dir.getOffsetY(), dir.getOffsetZ())) continue;
                    if (supported.contains(to) || !contacts.movable(to, other) || !add(to, other, island))
                        return Result.ATTACHED;
                    var next = new Node(to, island);
                    if ((dir == Direction.DOWN || dir == Direction.WEST) && naturalFoundation(other))
                        frontier.addFirst(next);
                    else frontier.addLast(next);
                }
            }
            return frontier.isEmpty() ? Result.FREE : Result.PENDING;
        }

    }

    private void drain(ServerWorld world) {
        long now = world.getTime();
        for (int i = 0; i < 64 && !later.isEmpty() && seeds.size() < MAX_SEEDS; i++) {
            var entry = later.firstEntry();
            if (entry.getValue() > now) break;
            seeds.add(later.pollFirstEntry().getKey());
        }
        // Bound promotion as well as traversal. In a dense excavation a component can
        // consume many queued seeds without needing a separate traversal for each one.
        for (int i = 0; i < VISITS && !overflow.isEmpty() && seeds.size() < MAX_SEEDS; i++)
            seeds.add(overflow.removeFirst());
        var access = WorldAccess.of(world);
        var supported = new HashSet<BlockPos>();
        int bodies = 0;
        for (int i = 0; i < VISITS && bodies < TRANSFERS; i++) {
            if (active == null) {
                if (seeds.isEmpty()) break;
                active = new Search(seeds.removeFirst(), 0);
            }
            var job = active;
            var result = job.step(world, access, supported);
            if (result == Result.PENDING) continue;
            active = null;
            for (var p : job.material.keySet()) {
                // A queued neighbour may still own a second, unvisited island.
                if (job.contacts.parts(p).length > 1 && !p.equals(job.seed)) continue;
                seeds.remove(p);
                later.remove(p);
                overflow.remove(p);
            }
            // A multi-tick search may span a cube unload/reload with a new owner at the same XYZ.
            if (result == Result.UNKNOWN || result == Result.FREE && !job.contacts.current(world)) {
                defer(job.seed, now);
                continue;
            }
            if (result == Result.ATTACHED) {
                for (var p : job.material.keySet())
                    if (job.contacts.parts(p).length == 1) supported.add(p);
                long checked = job.skipSeed | job.selected.getOrDefault(job.seed, 0L);
                if (job.material.containsKey(job.seed) && checked != 0
                        && (job.contacts.occupied(job.seed) & ~checked) != 0)
                    active = new Search(job.seed, checked);
                continue;
            }
            var first = job.material.firstEntry().getKey();
            if (BodySpatialIndex.query(world,new Box(first).expand(32)).stream()
                    .filter(BlockBodyEntity::physicsGravity).limit(MAX_NEARBY).count() >= MAX_NEARBY) {
                defer(first, now);
                continue;
            }
            if (job.timberOnly && job.material.size() <= 384)
                StructureCollapse.addCanopy(world, new BlockPos(job.x0, job.y0 - 1, job.z0), job.material);
            if (job.material.keySet().stream().anyMatch(p -> !WorldEditSafety.permitsNaturalDebris(world,p))) continue;
            var section = job.material;
            if (section.keySet().stream().anyMatch(p -> !WorldEditSafety.mayChange(world,p,null))) {
                defer(first, now);
                continue;
            }
            transferring = section.keySet();
            try {
                var body = BlockBodyEntity.assembleIslands(world, section, job.selected);
                body.setPhysicsGravity(true);
                for (var e : job.selected.entrySet()) {
                    if (job.contacts.occupied(e.getKey()) != e.getValue()) enqueue(e.getKey());
                }
                bodies++;
                // A connected building is one rigid body until a real cut divides it.
                // Never put simultaneous artificial seams through a resting contact manifold.
                if (section.size() > VISITS) break;
            } catch (IllegalArgumentException | IllegalStateException failure) {
                if (failure.getSuppressed().length > 0 || !section.entrySet().stream().allMatch(e ->
                        access.readIfLoaded(e.getKey()).filter(e.getValue()::equals).isPresent())) throw failure;
            } finally {
                transferring = Set.of();
            }
        }
    }
}
