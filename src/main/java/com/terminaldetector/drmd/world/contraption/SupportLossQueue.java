package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.world.PersistentState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import java.util.*;
import static com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse.*;

/** Server-thread support graph for committed edits. A pending frontier never holds a world or chunk ticket. */
public final class SupportLossQueue extends PersistentState {
    private static final int MAX_SEEDS = 16384, VISITS = 384, TRANSFERS = 2;
    // Soft limit for graph traversal only. Never interrupt an atomic transfer.
    private static final long SLICE_NS = 2_000_000L;
    // Keep medium buildings coherent. Split larger free components into
    // connected loads instead of clearing 32768 live blocks in one tick.
    static final int SECTION_CELLS = 1024, INTACT_CELLS = 6 * SECTION_CELLS;
    private static final Direction[] FACES = {Direction.UP, Direction.NORTH, Direction.SOUTH,
            Direction.EAST, Direction.WEST, Direction.DOWN};
    private static final Map<ServerWorld,SupportLossQueue> STATES = new WeakHashMap<>();
    // Fresh changes must remain responsive even with many pending unloaded
    // cubes. Overflow from this small window goes to the durable FIFO.
    private final LinkedHashSet<BlockPos> recent = new LinkedHashSet<>();
    private final LinkedHashSet<BlockPos> seeds = new LinkedHashSet<>();
    private final LinkedHashMap<BlockPos,Long> later = new LinkedHashMap<>();
    private final SupportOverflow overflow = new SupportOverflow();
    // A blast deletes many adjacent blocks in one tick. Keep only boundary
    // candidates, without reading a single neighbour from a chunk or ticket.
    private final SupportOverflow cleared = new SupportOverflow();
    // Diagonal oak and acacia branches have no shared face with the trunk. Probe
    // them after the cut but keep their admission separate from six-face supports.
    private final SupportOverflow branches = new SupportOverflow();
    private final SupportOverflow waitingBranches = new SupportOverflow();
    private long retryBranchesAt;
    // Allow one retry for transient spawn cancellation. A permanent veto from
    // glue or a mount must not create an infinite rescanning loop.
    private final LinkedHashSet<BlockPos> vetoed = new LinkedHashSet<>();
    private long clearedAt = Long.MIN_VALUE;
    private Search active, parked;
    private Detached detached;
    private long retryDetachedAt;

    /**
     * Removing a piece of a proven free component cannot give the remainder
     * new support. Reuse that proof only for whole cells and while neither a
     * remaining block nor any adjoining face has changed. A new brace,
     * a replacement cube or a reload sends all remaining branches back
     * through the ordinary support search, including disconnected islands.
     */
    private record Detached(SupportOverflow remaining, SupportCubes cubes, BlockPos spawn, int protection) {
        boolean touches(BlockPos pos) {
            if (remaining.contains(pos)) return true;
            for (var face : FACES) if (remaining.contains(pos.offset(face))) return true;
            return false;
        }
        boolean current(ServerWorld world) {
            return protection == WorldEditSafety.debrisProtection(world)
                && (protection <= 0 || spawn.equals(world.getSpawnPos()))
                && cubes.current(world);
        }
    }

    private void invalidateDetached() {
        if (detached == null) return;
        if (active != null && active.parent == detached) active = null;
        detached.remaining.drainInto(overflow);
        detached = null;
        retryDetachedAt = 0;
        markDirty();
    }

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
        queue.branches.restore(tag.getList("branches", NbtElement.COMPOUND_TYPE));
        return queue;
    }

    /** Re-run proofs from the initial coordinates after reload. Never restore stale
     * evidence of a missing neighbour, cached cuts, actor IDs or transfer permissions. */
    @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        var ready = new SupportOverflow();
        if (active != null) ready.add(active.seed);
        if (parked != null) ready.add(parked.seed);
        recent.forEach(ready::add);
        seeds.forEach(ready::add);
        later.keySet().forEach(ready::add);
        var pending = ready.snapshot();
        pending.addAll(overflow.snapshot());
        if (detached != null) pending.addAll(detached.remaining.snapshot());
        tag.put("pending", pending);
        if (!branches.isEmpty() || !waitingBranches.isEmpty()) {
            var wood = branches.snapshot();
            wood.addAll(waitingBranches.snapshot());
            tag.put("branches", wood);
        }
        return tag;
    }

    public static void changed(ServerWorld world, BlockPos pos) {
        var queue = STATES.get(world);
        if (queue != null && queue.clearedAt == world.getTime()) queue.cleared.remove(pos);
        if (queue != null && queue.detached != null && queue.detached.touches(pos)) queue.invalidateDetached();
        if (queue != null && queue.parked != null && queue.parked.watches(pos)) {
            queue.enqueue(queue.parked.seed);
            queue.parked = null;
        }
        if (queue != null && queue.active != null && queue.active.watches(pos)) {
            queue.fresh(queue.active.seed);
            queue.active = null;
        }
    }

    /** An opening hatch or a narrower replacement can remove a bearing patch
     * without leaving an air cell. Redstone-only and additive changes do not. */
    public static void replaced(ServerWorld world, BlockPos pos, BlockState before, BlockState after) {
        changed(world,pos);
        if (world.restoringBlockSnapshots || before.isAir() || before.isReplaceable()
                || after.isAir() || after.isReplaceable()) return;
        // Draining the last water can release a formerly fixed carrier even
        // when none of its quarter cells changed.
        if (after.getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock) {
            if (before.getBlock()==after.getBlock() && StructuralMaterials.wet(before)
                    && !StructuralMaterials.wet(after)) carved(world,pos);
            return;
        }
        // A non-replaceable attachment can replace a support directly
        // (for example via a structure edit), without an intermediate air cell.
        if (before.getBlock() != after.getBlock() && empty(after)) {
            if (!empty(before) && PhysicsProfileState.expanded(world)) {
                var queue = get(world);
                if (!queue.transferring.contains(pos))
                    for (var face : FACES) queue.fresh(pos.offset(face));
            }
            return;
        }
        if (!StructuralMaterials.shapedSupport(after)) return;
        boolean released = StructuralMaterials.wet(before) && !StructuralMaterials.wet(after) && inert(after);
        if (!released) {
            var old = StructuralMaterials.shapedSupport(before) ? StructuralMaterials.shape(before)
                    : net.minecraft.util.shape.VoxelShapes.fullCube();
            var next = StructuralMaterials.shape(after);
            if (old == next || !net.minecraft.util.shape.VoxelShapes.matchesAnywhere(old, next,
                    net.minecraft.util.function.BooleanBiFunction.ONLY_FIRST)) return;
        }
        if (!PhysicsProfileState.expanded(world)) return;
        var queue = get(world);
        if (queue.transferring.contains(pos)) return;
        if (inert(after) || StructuralMaterials.nativeRelease(after)) queue.fresh(pos.toImmutable());
        for (var face : FACES) queue.fresh(pos.offset(face));
    }

    /** Same palette state can lose a bearing face without invoking the ordinary removal hook.
     * Start at the changed cell too: a bottom cut can release it together with the load. */
    public static void carved(ServerWorld world, BlockPos pos) {
        if (!world.getServer().isOnThread()) return;
        changed(world, pos);
        if (world.restoringBlockSnapshots || !PhysicsProfileState.expanded(world)
                || !Contacts.supportMask(world, pos)) return;
        var queue = get(world);
        if (queue.transferring.contains(pos)) return;
        queue.fresh(pos.toImmutable());
        for (var face : FACES) queue.fresh(pos.offset(face));
    }

    private void fresh(BlockPos pos) {
        markDirty();
        vetoed.remove(pos);
        later.remove(pos);
        seeds.remove(pos);
        overflow.remove(pos);
        recent.addLast(pos);
        if (recent.size() > VISITS) enqueue(recent.removeFirst());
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
        else overflow.retryLast(pos);
    }

    /** A manual probe for stale structures in old saves. Never scan pristine chunks or
     * force a fall. An existing support, machine, claim or missing cube still vetoes it. */
    static boolean recheck(ServerWorld world, BlockPos at) {
        if (!world.getServer().isOnThread() || !PhysicsProfileState.expanded(world)
                || !WorldEditSafety.permitsNaturalDebris(world,at)) return false;
        var state = WorldAccess.of(world).readIfLoaded(at).orElse(null);
        if (state == null || !(inert(state) || StructuralMaterials.nativeRelease(state) || placedLeaves(state) || state.getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock
                && (Contacts.transferable(world,at) || Contacts.wetRigid(world,at)))) return false;
        get(world).fresh(at.toImmutable());
        return true;
    }

    private static boolean placedLeaves(BlockState state) {
        return state.getBlock() instanceof LeavesBlock && state.isIn(BlockTags.LEAVES)
                && state.contains(LeavesBlock.PERSISTENT) && state.get(LeavesBlock.PERSISTENT)
                && StructuralMaterials.eligible(state);
    }

    static void branchCandidates(SupportOverflow candidates, BlockPos trunk) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            if (x != 0 || z != 0) candidates.add(trunk.add(x, 1, z));
    }

    private void lostTrunk(BlockPos pos) {
        branchCandidates(branches,pos);
        markDirty();
    }

    public static void removed(ServerWorld world, BlockPos pos, BlockState previous) {
        var existing = STATES.get(world);
        if (existing != null && existing.transferring.contains(pos)) return;
        changed(world, pos);
        if (empty(previous) || !PhysicsProfileState.expanded(world)) return;
        var queue = get(world);
        long now = world.getTime();
        if (queue.clearedAt != now) {
            queue.cleared.clear();
            queue.clearedAt = now;
        }
        queue.cleared.add(pos);
        if (previous.isIn(BlockTags.LOGS)) queue.lostTrunk(pos);
        queue.recent.remove(pos);
        queue.seeds.remove(pos);
        queue.later.remove(pos);
        queue.overflow.remove(pos);
        for (var face : FACES) {
            var neighbour = pos.offset(face);
            if (!queue.cleared.contains(neighbour)) queue.fresh(neighbour);
        }
    }

    public static void tick(ServerWorld world) {
        var queue = get(world);
        if (queue.active == null && queue.parked == null && queue.recent.isEmpty() && (queue.detached == null || world.getTime() < queue.retryDetachedAt)
                && queue.seeds.isEmpty() && queue.overflow.isEmpty()
                && queue.branches.isEmpty() && (queue.waitingBranches.isEmpty() || world.getTime() < queue.retryBranchesAt)
                && (queue.later.isEmpty() || queue.later.firstEntry().getValue() > world.getTime())) return;
        if (!PhysicsProfileState.expanded(world)) {
            queue.invalidateDetached();
            // A profile switch pauses the work, but subsequent edits can invalidate
            // even the already explored part of an incomplete component.
            if (queue.parked != null) {
                queue.enqueue(queue.parked.seed);
                queue.parked = null;
            }
            if (queue.active != null) {
                queue.enqueue(queue.active.seed);
                queue.active = null;
            }
            return;
        }
        queue.markDirty();
        queue.drain(world);
    }

    private enum Result { PENDING, ATTACHED, UNKNOWN, FREE }

    private static final class Search {
        final BlockPos seed;
        boolean foreground;

        boolean watches(BlockPos pos) {
            return seed.equals(pos) || observed.containsKey(pos) || watched.contains(pos);
        }
        // A full cell is a single node. Disconnected portions at the same XYZ may lead
        // to different anchors, or rejoin via a neighbour and then move as one body.
        private record Node(BlockPos pos, CellSnapshot part) {}
        final ArrayDeque<Node> frontier = new ArrayDeque<>();
        final Map<BlockPos,Long> selected = new HashMap<>();
        final long skipSeed;
        final Map<BlockPos,BlockState> observed = new HashMap<>();
        LinkedHashMap<BlockPos,BlockState> material = new LinkedHashMap<>();
        final Contacts contacts = new Contacts();
        final Detached parent;
        final SupportCubes cubes;
        final SupportSection extent = new SupportSection(SECTION_CELLS);
        // Retain a bounded extension only while the entire body may still
        // fit. The smaller prefix preserves the original traversal order
        // including paired doors and the cut masks at the exact seam.
        final SupportSection intact;
        LinkedHashMap<BlockPos,BlockState> extension;
        // Seeing an unknown neighbour forbids detachment, but cannot hide an
        // actual anchor a few cells away at the edge of a loaded chunk.
        int unknownBudget = -1;
        // Once the first encodable section closes, do not retain another map of
        // BlockPos -> BlockState for the entire building. Keep two bits per ordinary
        // cell in 16³ pages: surface changes to watch and reached load-bearing cells.
        // Masks for individual cut islands still live in selected.
        final SupportOverflow watched = new SupportOverflow();
        final SupportOverflow suffix = new SupportOverflow();
        // Do not discard an unresolved proof at a fixed volume of buried
        // rock. Spill whole-cell work into section bitsets. Cut islands need
        // their individual masks and stay in the ordinary frontier.
        final SupportOverflow spill = new SupportOverflow();
        BlockPos release;
        BlockState releaseState;
        // Only oversize searches need a frozen selection. A different island at
        // the same position can still join the suffix through a distant bridge.
        Map<BlockPos,Long> prefixCuts;
        final Set<BlockPos> seam = new LinkedHashSet<>();
        final Set<BlockPos> fixtures = new HashSet<>();
        // Placed leaves never decay. Prove their own support after the trunk
        // has moved, without making a hedge carry an entire building.
        boolean foliage;
        SupportOverflow placedCrown;
        // These classifications only depend on an immutable palette entry. Never
        // memoize live cut geometry, permissions or chunk availability.
        final Map<BlockState,Boolean> passable = new IdentityHashMap<>();
        final Map<BlockState,Boolean> movable = new IdentityHashMap<>();
        boolean traversable(ServerWorld world, BlockPos at, BlockState state) {
            if (state.getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock) {
                if (contacts.movable(at,state)) return true;
                if (!StructuralMaterials.wet(state) || !Contacts.wetRigid(world,at)) return false;
            } else {
                if (movable.computeIfAbsent(state,BlastStructuralCollapse::inert)) return true;
                if (!StructuralMaterials.nativeRelease(state)) return false;
            }
            if (release == null) { release = at; releaseState = state; }
            return true;
        }

        Search(BlockPos seed, long skipSeed) { this(seed,skipSeed,null); }

        Search(BlockPos seed, long skipSeed, Detached parent) {
            this.parent = parent;
            this.cubes = parent == null ? new SupportCubes() : parent.cubes;
            this.intact = parent == null ? new SupportSection(INTACT_CELLS) : null;
            this.seed = seed;
            this.skipSeed = skipSeed;
            frontier.add(new Node(seed, null));
        }

        void preserveBuilding() {
            if (extension == null) return;
            material = extension;
            extension = null;
            suffix.clear();
            prefixCuts = null;
            seam.clear();
        }

        Map<BlockPos,Long> sectionCuts() { return prefixCuts == null ? selected : prefixCuts; }

        boolean inPrefix(BlockPos pos, CellSnapshot part) {
            return prefixCuts == null || (part == null ? material.containsKey(pos)
                    : (prefixCuts.getOrDefault(pos, 0L) & part.mask()) != 0);
        }

        boolean completed(BlockPos pos) {
            return material.containsKey(pos) && (pos.equals(seed) || contacts.parts(pos).length == 1);
        }

        boolean reached(BlockPos pos) {
            return material.containsKey(pos) || suffix.contains(pos);
        }

        void add(BlockPos pos, BlockState state, CellSnapshot part) {
            if (!reached(pos)) {
                BlockPos mate = null;
                if (BodyLocalDoors.supports(state)) {
                    mate = state.get(net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF)
                            == net.minecraft.block.enums.DoubleBlockHalf.LOWER ? pos.up() : pos.down();
                }
                boolean fits = intact != null && intact.admit(pos, mate);
                if (!extent.admit(pos, mate)) {
                    if (prefixCuts == null) {
                        prefixCuts = new HashMap<>(selected);
                        if (fits) extension = new LinkedHashMap<>(material);
                    }
                    suffix.add(pos);
                } else {
                    // Includes the other half of an already reserved door.
                    material.put(pos, state);
                }
                if (!fits) extension = null;
                if (extension != null) extension.put(pos,state);
            }
            if (part != null) selected.merge(pos, part.mask(), (a,b) -> a | b);
        }

        BlockState sample(ServerWorld world, SupportCubes.Slice slice, BlockPos pos) {
            var known = observed.get(pos);
            if (known != null) return known;
            // Outside the dimension there can never be a neighbour to retry.
            if (world.isOutOfHeightLimit(pos)) return net.minecraft.block.Blocks.AIR.getDefaultState();
            var state = cubes.sample(world, slice, pos);
            if (state != null) {
                if (!contacts.observe(world, pos, state)) return null;
                // Keep the identity of cut owners and their exact initial masks.
                if (prefixCuts == null || state.getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock)
                    observed.put(pos, state);
                else watched.add(pos);
            }
            return state;
        }

        Result step(ServerWorld world, SupportCubes.Slice slice, Set<BlockPos> supported) {
            if (unknownBudget == 0) return Result.UNKNOWN;
            if (unknownBudget > 0) unknownBudget--;
            var node = frontier.removeFirst();
            var from = node.pos;
            var state = sample(world, slice, from);
            if (state == null) return Result.UNKNOWN;
            var part = node.part;
            if (material.isEmpty()) {
                foliage = placedLeaves(state);
                if (!foliage && !traversable(world, from, state)) return Result.ATTACHED;
                for (var first : contacts.parts(from)) {
                    if (first == null || (first.mask() & skipSeed) == 0) {
                        part = first;
                        break;
                    }
                }
                if (part == null && contacts.occupied(from) != -1L) return Result.ATTACHED;
                add(from, state, part);
            }
            var source = contacts.material(from, state);
            for (var dir : FACES) {
                var to = from.offset(dir);
                if (reached(to) && !selected.containsKey(to)) continue;
                var other = sample(world, slice, to);
                if (other == null) {
                    if (unknownBudget < 0) unknownBudget = 48;
                    continue;
                }
                if (other.isAir()) continue;
                if (other.getBlock() instanceof LeavesBlock && placedLeaves(other)) {
                    if (!foliage) {
                        if (extension != null || inPrefix(from,part)) {
                            if (placedCrown == null) placedCrown = new SupportOverflow();
                            placedCrown.add(to);
                        }
                        continue;
                    }
                } else if (passable.computeIfAbsent(other,BlastStructuralCollapse::empty)) {
                    if (foliage && other.getBlock() instanceof LeavesBlock) return Result.ATTACHED;
                    if ((extension != null || inPrefix(from, part)) && StructuralMaterials.fixture(other)) fixtures.add(to);
                    continue;
                }
                var neighbour = contacts.material(to, other);
                for (var island : contacts.parts(to)) {
                    if (island != null && (selected.getOrDefault(to, 0L) & island.mask()) != 0) continue;
                    if (!contacts.touching(source, part, neighbour, island,
                            dir.getOffsetX(), dir.getOffsetY(), dir.getOffsetZ())) continue;
                    if (supported.contains(to) || !(foliage ? placedLeaves(other) : traversable(world, to, other))
                            || !WorldEditSafety.permitsNaturalDebris(world, to)) return Result.ATTACHED;
                    if (parent != null && (!parent.remaining.contains(to) || island != null))
                        return Result.UNKNOWN;
                    add(to, other, island);
                    // The initial traversal already checked every face beyond
                    // this section. Do not expand those same branches again.
                    if (parent != null && !inPrefix(to, island)) continue;
                    if (prefixCuts != null && inPrefix(from, part) && !inPrefix(to, island)) seam.add(to);
                    if (dir == Direction.DOWN && naturalFoundation(other))
                        frontier.addFirst(new Node(to, island));
                    else if (island == null && frontier.size() >= 4 * VISITS) spill.add(to);
                    else frontier.addLast(new Node(to, island));
                }
            }
            if (frontier.isEmpty() && !spill.isEmpty()) frontier.addLast(new Node(spill.removeFirst(), null));
            if (!frontier.isEmpty()) return Result.PENDING;
            return unknownBudget < 0 ? Result.FREE : Result.UNKNOWN;
        }

    }

    private void drain(ServerWorld world) {
        long start = System.nanoTime();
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
        var slice = new SupportCubes.Slice();
        if (!waitingBranches.isEmpty() && now >= retryBranchesAt) {
            waitingBranches.drainInto(branches);
            retryBranchesAt = 0;
        }
        // Separate unavailable corners so they cannot starve the next tree.
        // Never let an unobserved corner activate arbitrary masonry.
        for (int i=0; i<32 && !branches.isEmpty(); i++) {
            var pos = branches.removeFirst();
            if (world.isOutOfHeightLimit(pos)) continue;
            var branch = slice.state(world,pos);
            if (branch == null) {
                if (waitingBranches.isEmpty()) retryBranchesAt = now + 40;
                waitingBranches.add(pos);
            } else if (branch.isIn(BlockTags.LOGS) && !recent.contains(pos)) enqueue(pos);
        }
        // Preserve progress on a large background traversal while giving
        // current edits a turn. At most one graph can be parked. In particular
        // a detached owner's staged section must never be parked independently.
        boolean oldFirst = (now & 3) == 0;
        if (!oldFirst && !recent.isEmpty() && parked == null && active != null
                && active.parent == null && !active.foreground) {
            parked = active;
            active = null;
        }
        // Cold traversal of a multi-storey building could take over two seconds
        // before its first gravity tick. Only extend a foreground traversal that
        // already spans a full batch and still fits one body. The hard node and
        // transfer limits stay identical for terrain and player edits.
        long sliceNanos = active != null && active.foreground && active.material.size() >= VISITS
                && (active.prefixCuts == null || active.extension != null) ? 2 * SLICE_NS : SLICE_NS;
        int bodies = 0;
        for (int i = 0; i < VISITS && bodies < TRANSFERS; i++) {
            // Always make progress, even on the first tick after a GC pause.
            if (i > 0 && ((i & 7) == 0 || bodies != 0)
                    && System.nanoTime() - start >= sliceNanos) break;
            if (active == null) {
                boolean backlog = parked != null || !seeds.isEmpty() || detached != null && now >= retryDetachedAt;
                boolean urgent = !recent.isEmpty() && (!oldFirst || i > 0 || !backlog);
                if (!urgent && parked != null) {
                    active = parked;
                    parked = null;
                } else if (!urgent && detached != null && now >= retryDetachedAt) {
                    active = new Search(detached.remaining.first(), 0, detached);
                } else {
                    if (!urgent && seeds.isEmpty()) break;
                    var seed = (urgent ? recent : seeds).removeFirst();
                    if (detached != null && detached.remaining.contains(seed)) continue;
                    if (supported.contains(seed) || slice.air(world, seed)) continue;
                    active = new Search(seed, 0);
                    active.foreground = urgent;
                }
            }
            var job = active;
            // A finished search may have yielded before committing. The same
            // change listeners guard it while parked, and the usual owner,
            // cut and permission checks still run before any world mutation.
            var result = job.frontier.isEmpty() ? Result.FREE : job.step(world, slice, supported);
            if (result == Result.FREE && i > 0 && job.material.size() >= VISITS
                    && System.nanoTime() - start >= sliceNanos) break;
            if (result == Result.PENDING) continue;
            active = null;
            if (job.parent != null && result != Result.FREE) {
                invalidateDetached();
                break;
            }
            if (result == Result.FREE) job.preserveBuilding();
            // A single cut under a tower usually leaves just five other
            // candidates. Avoid probing three queues thousands of times on
            // the same tick that must also take ownership of the building.
            if (overflow.isEmpty() && recent.size() + seeds.size() + later.size() < job.material.size()) {
                recent.removeIf(job::completed);
                seeds.removeIf(job::completed);
                later.keySet().removeIf(job::completed);
            } else {
                for (var p : job.material.keySet()) {
                    // A queued neighbour may still own a second, unvisited island.
                    if (job.contacts.parts(p).length > 1 && !p.equals(job.seed)) continue;
                    recent.remove(p);
                    seeds.remove(p);
                    later.remove(p);
                    overflow.remove(p);
                }
            }
            if (job.parent == null && !job.suffix.isEmpty()) {
                // A different island in a visited suffix cell might require a separate traversal.
                for (var pos : job.selected.keySet())
                    if (job.contacts.parts(pos).length > 1) job.suffix.remove(pos);
                recent.removeIf(job.suffix::contains);
                seeds.removeIf(job.suffix::contains);
                later.keySet().removeIf(job.suffix::contains);
                overflow.removeAll(job.suffix);
            }
            // A multi-tick search may span a cube unload/reload with a new owner at the same XYZ.
            if (result == Result.UNKNOWN || result == Result.FREE && (!job.contacts.current(world)
                    || !(job.parent == null ? job.cubes.current(world) : job.parent.current(world)))) {
                if (job.parent != null) invalidateDetached();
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
            if (job.release != null) {
                // Releasing one native owner may change the next one (double
                // chest, fluid update, redstone). Never replay cached inventory
                // or reuse the old proof for a second mutation.
                if (job.parent != null) { invalidateDetached(); break; }
                if (releaseNative(world, slice, job, now)) bodies++;
                slice.reset();
                supported.clear();
                continue;
            }
            var owner = job.parent;
            if (detached == null && !job.suffix.isEmpty() && job.selected.isEmpty()) {
                // One compact bit per occupied cell survives the proof. Store
                // no cached permission, profile or shape in persistent data.
                job.material.keySet().forEach(job.suffix::add);
                detached = new Detached(job.suffix,job.cubes,world.getSpawnPos(),
                        WorldEditSafety.debrisProtection(world));
                retryDetachedAt = 0;
                // This traversal already collected the first connected
                // section. Reuse it rather than visiting its 1024 cells twice.
                owner = detached;
            }
            var first = job.material.firstEntry().getKey();
            if (atCapacity(world,new Box(first))) {
                // Backpressure is temporary. Do not re-scan the entire
                // building or displace unrelated edits while bodies settle.
                if (owner != null) retryDetachedAt = now + 40;
                else defer(first, now);
                continue;
            }
            var section = job.material;
            int beforeCrown = section.size();
            StructureCollapse.addCanopy(section, access::readIfLoaded,
                    p -> WorldEditSafety.permitsNaturalDebris(world,p), job.fixtures);
            if (section.keySet().stream().anyMatch(p -> !WorldEditSafety.permitsNaturalDebris(world,p))) {
                if (owner != null) invalidateDetached();
                continue;
            }
            if (section.keySet().stream().anyMatch(p -> !slice.mayTransfer(world,p))) {
                if (owner != null) retryDetachedAt = now + 40;
                else defer(first, now);
                continue;
            }
            // Assembly clears its own cells quietly, bypassing the removal
            // hook. A paused search which sampled one of them must restart.
            if (parked != null && section.keySet().stream().anyMatch(parked::watches)) {
                enqueue(parked.seed);
                parked = null;
            }
            transferring = section.keySet();
            try {
                var body = BlockBodyEntity.assembleIslands(world, section, job.sectionCuts());
                body.setPhysicsGravity(true);
                vetoed.remove(first);
                if (job.placedCrown != null) job.placedCrown.drainInto(overflow);
                // This transfer suppressed its own removal hook while rolling back
                // was possible. Only now wake independent branches of these logs.
                for (var entry : section.entrySet())
                    if (entry.getValue().isIn(BlockTags.LOGS)) lostTrunk(entry.getKey());
                if (section.size() > beforeCrown)
                    StructureCollapse.tipFelledTree(body, section);
                StructureCollapse.releaseFixtures(world,job.fixtures,p -> WorldEditSafety.permitsNaturalDebris(world,p));
                if (owner != null) {
                    if (detached == owner) {
                        section.keySet().forEach(detached.remaining::remove);
                        if (detached.remaining.isEmpty()) detached = null;
                    }
                } else {
                    // Split islands can change the geometry of a retained
                    // owner, so each such seam needs an independent proof.
                    for (var p : job.seam) enqueue(p);
                }
                for (var e : job.sectionCuts().entrySet()) {
                    if (job.contacts.occupied(e.getKey()) != e.getValue()) enqueue(e.getKey());
                }
                bodies++;
                // A building that fits one body still transfers intact.
                if (section.size() > VISITS) break;
            } catch (IllegalArgumentException | IllegalStateException failure) {
                if (failure.getSuppressed().length > 0 || !section.entrySet().stream().allMatch(e ->
                        access.readIfLoaded(e.getKey()).filter(e.getValue()::equals).isPresent())) throw failure;
                // A socket, Create glue or a cancelled spawn can veto this
                // piece. Keep the remainder, but don't turn every cell into
                // a new full-building search while the veto is in force.
                if (owner != null && detached == owner) retryDetachedAt = now + 200;
                else if (owner == null && vetoed.add(first)) {
                    if (vetoed.size() > VISITS) vetoed.removeFirst();
                    defer(first, now);
                }
            } finally {
                transferring = Set.of();
                slice.reset();
                supported.clear();
            }
        }
    }

    private boolean releaseNative(ServerWorld world, SupportCubes.Slice slice, Search job, long now) {
        var pos = job.release;
        if (world.restoringBlockSnapshots || !WorldEditSafety.permitsNaturalDebris(world, pos)
                || !WorldEditSafety.permitsNaturalDebris(world, job.seed)) return false;
        if (!slice.mayTransfer(world, pos) || slice.state(world,pos) != job.releaseState) {
            defer(job.seed,now);
            return false;
        }
        if (BodyJointRegistry.get(world).occupiedSocket(pos)) return false;
        try {
            CreateAssembly.rejectGlue(world, Set.of(pos), pos, pos);
        } catch (CreateAssembly.GlueConflict fixed) {
            return false;
        }
        var owner = job.releaseState.hasBlockEntity() ? world.getBlockEntity(pos) : null;
        if (owner instanceof com.terminaldetector.drmd.world.micro.CarvedBlockEntity cut) {
            if (!cut.releaseWetRubble(world)) return false;
        } else {
            // Native break keeps the water source, loot table and inventory scatter.
            // Do not separately copy stacks, drop contents or add this cell to a hull.
            if (job.releaseState.hasBlockEntity() && (!(owner instanceof net.minecraft.inventory.Inventory)
                    || owner.isRemoved() || !owner.getType().supports(job.releaseState))) {
                defer(job.seed,now);
                return false;
            }
            if (!world.breakBlock(pos, true)) return false;
        }
        for (var face : FACES) fresh(pos.offset(face));
        return true;
    }
}
