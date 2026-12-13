package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.physics.MaskIslands;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.geometry.RigidTerrainBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;
import java.util.function.Function;

/** Local fracture after subtracting material inside one moving cell. The graph nodes
 * are connected portions of the 4³ lattice. A brace may reconnect two such portions
 * through other cells. No world reads, per-voxel objects or copies of the hull. */
final class BodyCutTopology {
    private static final Direction[] FACES = Direction.values();
    private static final CellSnapshot[] EMPTY = {}, WHOLE = {null};

    private BodyCutTopology() {}

    static List<Map<BlockPos,Long>> detached(Function<BlockPos,BlockBodyEntity.Cell> before,
                                            BlockPos target, CellSnapshot remaining) {
        return detached(new Grid() {
            private final BlastStructuralCollapse.Contacts contacts = new BlastStructuralCollapse.Contacts();
            private final Map<BlockPos,CellSnapshot[]> partials = new HashMap<>();

            @Override public CellSnapshot[] parts(BlockPos pos) {
                var cell = before.apply(pos);
                if (cell == null) return EMPTY;
                if (cell.cut() == null) return WHOLE;
                return partials.computeIfAbsent(pos, p -> islands(cell.cut()));
            }

            private BlockState material(BlockPos pos) {
                var state = before.apply(pos).state();
                return state.getBlock() instanceof RigidTerrainBlock ? OrganicMaterials.materialSource(state) : state;
            }

            @Override public boolean touching(Part a, Part b, Direction d) {
                return contacts.touching(material(a.pos), a.cut, material(b.pos), b.cut,
                        d.getOffsetX(), d.getOffsetY(), d.getOffsetZ());
            }

            @Override public boolean core(BlockPos pos) {
                return BodyControlCore.isCore(before.apply(pos).state());
            }
        }, target, remaining);
    }

    interface Grid {
        CellSnapshot[] parts(BlockPos pos);
        boolean touching(Part a, Part b, Direction d);
        boolean core(BlockPos pos);
    }

    record Part(BlockPos pos, CellSnapshot cut) {
        long mask() { return cut == null ? MicroGrid.FULL : cut.mask(); }
    }

    static CellSnapshot[] islands(CellSnapshot cut) {
        if (cut == null) return WHOLE;
        long[] masks = MaskIslands.components(cut.mask());
        if (masks.length == 1) return new CellSnapshot[]{cut};
        var result = new CellSnapshot[masks.length];
        for (int i=0; i<masks.length; i++)
            result[i] = new CellSnapshot(masks[i], cut.revision(), cut.lastOperation());
        return result;
    }

    /** Every newly disconnected component must contain a surviving piece of a
     * changed island or the far endpoint of one of its broken bonds. Track those
     * boundaries separately so disconnected legacy geometry stays with its owner. */
    static List<Map<BlockPos,Long>> detached(Grid grid, BlockPos target, CellSnapshot remaining) {
        var original = grid.parts(target);
        long occupied = 0;
        for (var cut : original) occupied |= cut == null ? MicroGrid.FULL : cut.mask();
        if (remaining.mask() == 0 || (remaining.mask() & ~occupied) != 0)
            throw new IllegalArgumentException("Expected a non-empty subtractive cut");
        if (occupied == remaining.mask()) return List.of();

        var after = islands(remaining);
        var boundaries = new ArrayList<List<Part>>();
        for (var cut : original) {
            var old = new Part(target, cut);
            if ((old.mask() & ~remaining.mask()) == 0) continue;
            var boundary = new ArrayList<Part>();
            for (var part : after)
                if ((part.mask() & old.mask()) != 0) boundary.add(new Part(target, part));
            int survivors = boundary.size();
            for (var d : FACES) {
                var pos = target.offset(d);
                for (var other : grid.parts(pos)) {
                    var peer = new Part(pos, other);
                    if (!grid.touching(old, peer, d)) continue;
                    boolean retained = false;
                    for (int i = 0; i < survivors && !retained; i++)
                        retained = grid.touching(boundary.get(i), peer, d);
                    if (!retained) boundary.add(peer);
                }
            }
            if (boundary.size() > 1) boundaries.add(boundary);
        }
        if (boundaries.isEmpty()) return List.of();

        var pending = new LinkedHashSet<Part>();
        boundaries.forEach(pending::addAll);
        var owners = new HashMap<Part,Piece>();
        var pieces = new ArrayList<Piece>();
        var queue = new ArrayDeque<Part>();
        while (!pending.isEmpty()) {
            var piece = new Piece();
            piece.add(pending.getFirst(), queue);
            while (!queue.isEmpty()) {
                var node = queue.removeFirst();
                if (pending.remove(node)) {
                    // A short local bypass can prove all bonds intact on a large hull.
                    if (pieces.isEmpty() && pending.isEmpty()) return List.of();
                    owners.put(node, piece);
                }
                for (var d : FACES) {
                    var pos = node.pos.offset(d);
                    long seen = piece.cells.getOrDefault(pos, 0L);
                    if (seen == MicroGrid.FULL) continue;
                    for (var cut : pos.equals(target) ? after : grid.parts(pos)) {
                        var peer = new Part(pos, cut);
                        if ((seen & peer.mask()) == 0 && grid.touching(node, peer, d)) piece.add(peer, queue);
                    }
                }
            }
            piece.hasCore = piece.cells.keySet().stream().anyMatch(grid::core);
            pieces.add(piece);
        }

        // Two original islands can have shared the same external beam. The resulting
        // pieces are then one family and only one of them retains the parent identity.
        for (var boundary : boundaries) {
            var root = owners.get(boundary.getFirst()).root();
            for (var part : boundary) owners.get(part).root().parent = root;
        }
        var keep = new HashMap<Piece,Piece>();
        for (var piece : pieces) keep.merge(piece.root(), piece, Piece::keeper);
        return pieces.stream().filter(p -> keep.get(p.root()) != p)
                .sorted(Comparator.comparing(p -> p.first, ORDER))
                .map(p -> Collections.unmodifiableMap(p.cells)).toList();
    }

    private static final Comparator<Part> ORDER = Comparator.comparingInt((Part p) -> p.pos.getX())
            .thenComparingInt(p -> p.pos.getY()).thenComparingInt(p -> p.pos.getZ())
            .thenComparingInt(p -> Long.numberOfTrailingZeros(p.mask()));

    private static final class Piece {
        private final Map<BlockPos,Long> cells = new LinkedHashMap<>();
        private Piece parent = this;
        private Part first;
        private int volume;
        private boolean hasCore;

        void add(Part part, Deque<Part> queue) {
            cells.merge(part.pos, part.mask(), (a,b) -> a | b);
            volume += Long.bitCount(part.mask());
            if (first == null || ORDER.compare(part, first) < 0) first = part;
            queue.addLast(part);
        }

        Piece root() {
            if (parent != this) parent = parent.root();
            return parent;
        }

        static Piece keeper(Piece a, Piece b) {
            if (a.hasCore != b.hasCore) return a.hasCore ? a : b;
            if (a.volume != b.volume) return a.volume > b.volume ? a : b;
            return ORDER.compare(a.first, b.first) <= 0 ? a : b;
        }
    }
}
