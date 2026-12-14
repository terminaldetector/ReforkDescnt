package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.world.PersistentState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import java.util.*;
import static com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse.*;

/** Server-thread support graph for committed edits. A pending frontier never holds a world or chunk ticket. */
public final class SupportLossQueue extends PersistentState {
    private static final int MAX_SEEDS = 16384, MAX_GEOLOGY = 2 * BlockBodyEntity.MAX_BLOCKS, VISITS = 384, TRANSFERS = 2;
    private static final Direction[] FACES = {Direction.UP, Direction.NORTH, Direction.SOUTH,
            Direction.EAST, Direction.WEST, Direction.DOWN};
    private static final Map<ServerWorld,SupportLossQueue> STATES = new WeakHashMap<>();
    private final LinkedHashSet<BlockPos> seeds = new LinkedHashSet<>();
    private final LinkedHashMap<BlockPos,Long> later = new LinkedHashMap<>();
    private final SupportOverflow overflow = new SupportOverflow();
    private Search active;
    private Set<BlockPos> transferring = Set.of();

    private static final Type<SupportLossQueue> TYPE = new Type<>(SupportLossQueue::new, SupportLossQueue::read, null);
    private SupportLossQueue() {}

    private static SupportLossQueue get(ServerWorld world) {
        return STATES.computeIfAbsent(world, w ->
                w.getPersistentStateManager().getOrCreate(TYPE, "drmd_support_loss"));
    }

    static SupportLossQueue read(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        var queue = new SupportLossQueue();
        queue.overflow.restore(tag.getList("pending", NbtElement.COMPOUND_TYPE));
        return queue;
    }

    /** Re-run proofs from the initial coordinates after reload. Never restore stale
     * evidence of a missing neighbour, cached cuts, actor IDs or transfer permissions. */
    @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        var ready = new SupportOverflow();
        if (active != null) ready.add(active.seed);
        seeds.forEach(ready::add);
        later.keySet().forEach(ready::add);
        var pending = ready.snapshot();
        pending.addAll(overflow.snapshot());
        tag.put("pending", pending);
        return tag;
    }

    public static void changed(ServerWorld world, BlockPos pos) {
        var queue = STATES.get(world);
        if (queue != null && queue.active != null
                && (queue.active.seed.equals(pos) || queue.active.observed.containsKey(pos) || queue.active.watched.contains(pos))) {
            queue.enqueue(queue.active.seed);
            queue.active = null;
        }
    }

    /** An opening hatch or a narrower replacement can remove a bearing patch
     * without leaving an air cell. Redstone-only and additive changes do not. */
    public static void replaced(ServerWorld world, BlockPos pos, BlockState before, BlockState after) {
        changed(world,pos);
        if (world.restoringBlockSnapshots || before.isAir() || before.isReplaceable()
                || after.isAir() || after.isReplaceable() || !changingSupport(after)) return;
        if (!partialMaterial(after) || !inert(after) || !inert(before)) return;
        var old = partialMaterial(before) ? StructuralMaterials.shape(before)
                : net.minecraft.util.shape.VoxelShapes.fullCube();
        var next = StructuralMaterials.shape(after);
        if (old == next || !net.minecraft.util.shape.VoxelShapes.matchesAnywhere(old, next,
                net.minecraft.util.function.BooleanBiFunction.ONLY_FIRST)) return;
        if (!PhysicsProfileState.expanded(world)) return;
        var queue = get(world);
        if (queue.transferring.contains(pos)) return;
        queue.enqueue(pos.toImmutable());
        for (var face : FACES) queue.enqueue(pos.offset(face));
    }

    private static boolean changingSupport(BlockState state) {
        var block = state.getBlock();
        return block instanceof net.minecraft.block.DoorBlock || block instanceof net.minecraft.block.TrapdoorBlock
                || block instanceof net.minecraft.block.FenceGateBlock || block instanceof net.minecraft.block.SlabBlock
                || block instanceof net.minecraft.block.StairsBlock || block instanceof net.minecraft.block.FenceBlock
                || block instanceof net.minecraft.block.WallBlock || block instanceof net.minecraft.block.PaneBlock;
    }

    /** Same palette state can lose a bearing face without invoking the ordinary removal hook.
     * Start at the changed cell too: a bottom cut can release it together with the load. */
    public static void carved(ServerWorld world, BlockPos pos) {
        if (!world.getServer().isOnThread()) return;
        changed(world, pos);
        if (world.restoringBlockSnapshots || !PhysicsProfileState.expanded(world)
                || !Contacts.transferable(world, pos)) return;
        var queue = get(world);
        if (queue.transferring.contains(pos)) return;
        queue.enqueue(pos.toImmutable());
        for (var face : FACES) queue.enqueue(pos.offset(face));
    }

    private void enqueue(BlockPos pos) {
        markDirty();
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
        var queue = get(world);
        for (var face : FACES) queue.enqueue(pos.offset(face));
    }

    public static void tick(ServerWorld world) {
        var queue = get(world);
        if (queue.active == null && queue.seeds.isEmpty() && queue.overflow.isEmpty()
                && (queue.later.isEmpty() || queue.later.firstEntry().getValue() > world.getTime())) return;
        if (!PhysicsProfileState.expanded(world)) {
            // A profile switch pauses the work, but subsequent edits can invalidate
            // even the already explored part of an incomplete component.
            if (queue.active != null) {
                queue.enqueue(queue.active.seed);
                queue.active = null;
            }
            return;
        }
        queue.markDirty();
        queue.drain(world);
    }

    private enum Result { PENDING, ATTACHED, UNKNOWN, LIMIT, FREE }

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
        final SupportSection extent = new SupportSection();
        // Once the first encodable section closes, do not retain another map of
        // BlockPos -> BlockState for the entire building. Keep two bits per ordinary
        // cell in 16³ pages: surface changes to watch and reached load-bearing cells.
        // Masks for individual cut islands still live in selected.
        final SupportOverflow watched = new SupportOverflow();
        final SupportOverflow suffix = new SupportOverflow();
        int geologicalCells;
        // Only oversize searches need a frozen selection. A different island at
        // the same position can still join the suffix through a distant bridge.
        Map<BlockPos,Long> prefixCuts;
        final Set<BlockPos> seam = new LinkedHashSet<>();
        int y0;
        boolean timberOnly = true;
        Search(BlockPos seed, long skipSeed) {
            this.seed = seed;
            this.skipSeed = skipSeed;
            y0 = seed.getY();
            frontier.add(new Node(seed, null));
        }

        Map<BlockPos,Long> sectionCuts() { return prefixCuts == null ? selected : prefixCuts; }

        boolean inPrefix(BlockPos pos, CellSnapshot part) {
            return prefixCuts == null || (part == null ? material.containsKey(pos)
                    : (prefixCuts.getOrDefault(pos, 0L) & part.mask()) != 0);
        }

        boolean reached(BlockPos pos) {
            return material.containsKey(pos) || suffix.contains(pos);
        }

        boolean add(BlockPos pos, BlockState state, CellSnapshot part) {
            if (!reached(pos)) {
                // The cap bounds exploration of continuous planetary rock, not
                // engineered buildings. Never treat exhaustion as a free face.
                if (naturalFoundation(state) && ++geologicalCells > MAX_GEOLOGY) return false;
                BlockPos mate = null;
                if (BodyLocalDoors.supports(state)) {
                    mate = state.get(net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF)
                            == net.minecraft.block.enums.DoubleBlockHalf.LOWER ? pos.up() : pos.down();
                }
                if (!extent.admit(pos, mate)) {
                    if (prefixCuts == null) {
                        prefixCuts = new HashMap<>(selected);
                    }
                    suffix.add(pos);
                } else {
                    // The other half of an already reserved door.
                    material.put(pos, state);
                }
                y0 = Math.min(y0,pos.getY());
                timberOnly &= state.isIn(BlockTags.LOGS);
            }
            if (part != null) selected.merge(pos, part.mask(), (a,b) -> a | b);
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
                // Keep the identity of cut owners and their exact initial masks.
                if (prefixCuts == null || state.getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock)
                    observed.put(pos, state);
                else watched.add(pos);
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
                if (!add(from, state, part)) return Result.LIMIT;
            }
            var source = contacts.material(from, state);
            for (var dir : FACES) {
                var to = from.offset(dir);
                if (reached(to) && !selected.containsKey(to)) continue;
                var other = sample(world, access, to);
                if (other == null) return Result.UNKNOWN;
                if (empty(other)) continue;
                var neighbour = contacts.material(to, other);
                for (var island : contacts.parts(to)) {
                    if (island != null && (selected.getOrDefault(to, 0L) & island.mask()) != 0) continue;
                    if (!contacts.touching(source, part, neighbour, island,
                            dir.getOffsetX(), dir.getOffsetY(), dir.getOffsetZ())) continue;
                    if (supported.contains(to) || !contacts.movable(to, other)
                            || !WorldEditSafety.permitsNaturalDebris(world, to)) return Result.ATTACHED;
                    if (!add(to, other, island)) return Result.LIMIT;
                    if (prefixCuts != null && inPrefix(from, part) && !inPrefix(to, island)) seam.add(to);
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
            if (!job.suffix.isEmpty()) {
                // A different island in a visited suffix cell might require a separate traversal.
                for (var pos : job.selected.keySet())
                    if (job.contacts.parts(pos).length > 1) job.suffix.remove(pos);
                seeds.removeIf(job.suffix::contains);
                later.keySet().removeIf(job.suffix::contains);
                overflow.removeAll(job.suffix);
            }
            // A multi-tick search may span a cube unload/reload with a new owner at the same XYZ.
            if (result == Result.UNKNOWN || result == Result.FREE && (!job.contacts.current(world)
                    || !job.watched.allLoaded(access::isVolumeAvailable))) {
                defer(job.seed, now);
                continue;
            }
            // A memory limit is not evidence of a support. Never memoize it as an anchor.
            if (result == Result.LIMIT) continue;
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
            if (job.prefixCuts == null && job.timberOnly && job.material.size() <= 384)
                StructureCollapse.addCanopy(world, new BlockPos(first.getX(), job.y0 - 1, first.getZ()), job.material);
            var section = job.material;
            if (section.keySet().stream().anyMatch(p -> !WorldEditSafety.permitsNaturalDebris(world,p))) continue;
            if (section.keySet().stream().anyMatch(p -> !WorldEditSafety.mayChange(world,p,null))) {
                defer(first, now);
                continue;
            }
            transferring = section.keySet();
            try {
                var body = BlockBodyEntity.assembleIslands(world, section, job.sectionCuts());
                body.setPhysicsGravity(true);
                // A prior proof does not survive a transfer: neighbouring machines
                // may have placed a prop. Recheck each independent branch at the seam.
                for (var p : job.seam) enqueue(p);
                for (var e : job.sectionCuts().entrySet()) {
                    if (job.contacts.occupied(e.getKey()) != e.getValue()) enqueue(e.getKey());
                }
                bodies++;
                // A building that fits one body still transfers intact.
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
