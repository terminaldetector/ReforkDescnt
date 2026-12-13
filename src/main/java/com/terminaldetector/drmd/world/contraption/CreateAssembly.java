package com.terminaldetector.drmd.world.contraption;

import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Registry-only bridge. A BlockBody stores block states, never Create kinetic networks,
 * inventories, mounted storage, glue ownership or block entity data. */
public final class CreateAssembly {
    private static final Identifier GLUE = Identifier.of("create", "super_glue");
    private static final Identifier GIRDER = Identifier.of("create", "metal_girder");
    private static final Direction[] FACES = Direction.values();
    private static final Set<String> MATERIALS = materials();

    private CreateAssembly() {}

    private static Set<String> materials() {
        var ids = new HashSet<>(Set.of(
            "andesite_casing", "brass_casing", "copper_casing", "railway_casing",
            "shadow_steel_casing", "refined_radiance_casing",
            "raw_zinc_block", "zinc_block", "andesite_alloy_block", "industrial_iron_block",
            "weathered_iron_block", "brass_block", "rose_quartz_block", "rose_quartz_tiles",
            "small_rose_quartz_tiles", "andesite_bars", "brass_bars", "copper_bars", "metal_girder"));
        for (String glass : Set.of("tiled_glass", "framed_glass", "horizontal_framed_glass", "vertical_framed_glass",
                "oak_window", "spruce_window", "birch_window", "jungle_window", "acacia_window", "dark_oak_window",
                "mangrove_window", "crimson_window", "warped_window", "cherry_window", "bamboo_window",
                "ornate_iron_window", "industrial_iron_window", "weathered_iron_window")) {
            ids.add(glass);
            ids.add(glass + "_pane");
        }
        for (String stone : Set.of("granite", "diorite", "andesite", "calcite", "dripstone", "deepslate", "tuff",
                "asurine", "crimsite", "limestone", "ochrum", "scoria", "scorchia", "veridium")) {
            ids.add(stone);
            ids.add(stone + "_pillar");
            ids.add("layered_" + stone);
            for (String shape : Set.of("", "_stairs", "_slab", "_wall")) {
                ids.add("cut_" + stone + shape);
                ids.add("polished_cut_" + stone + shape);
                ids.add("cut_" + stone + (shape.isEmpty() ? "_bricks" : "_brick" + shape));
                ids.add("small_" + stone + (shape.isEmpty() ? "_bricks" : "_brick" + shape));
            }
        }
        for (String wax : Set.of("", "waxed_"))
            for (String age : Set.of("", "exposed_", "weathered_", "oxidized_"))
                for (String tile : Set.of("copper_tile", "copper_shingle"))
                    for (String shape : Set.of("s", "_stairs", "_slab"))
                        ids.add(wax + age + tile + shape);
        return Set.copyOf(ids);
    }

    enum Kind { OTHER, MATERIAL, PROTECTED }

    static Kind classify(Identifier id, boolean blockEntity, boolean fluid) {
        if (!"create".equals(id.getNamespace())) return Kind.OTHER;
        return !blockEntity && !fluid && MATERIALS.contains(id.getPath()) ? Kind.MATERIAL : Kind.PROTECTED;
    }

    static Kind classify(BlockState state) {
        var id = Registries.BLOCK.getId(state.getBlock());
        if (!"create".equals(id.getNamespace())) return Kind.OTHER;
        var kind = classify(id, state.hasBlockEntity(), !state.getFluidState().isEmpty());
        return kind == Kind.MATERIAL && state.getHardness(EmptyBlockView.INSTANCE, BlockPos.ORIGIN) < 0
            ? Kind.PROTECTED : kind;
    }

    static boolean girder(BlockState state) {
        return GIRDER.equals(Registries.BLOCK.getId(state.getBlock()));
    }

    /** Manual selection only. Physical fragments and blueprints can deliberately have gaps. */
    public static boolean connected(Set<BlockPos> cells, BlockPos first, BlockPos last) {
        return connected(cells, first, last, (p,q) -> true);
    }

    /** Inert selections may include rigid cuts. A shared grid face alone cannot span an opening. */
    public static boolean connected(ServerWorld world, java.util.Map<BlockPos,BlockState> cells,
                                    BlockPos first, BlockPos last) {
        var contacts = new BlastStructuralCollapse.Contacts();
        boolean split = false;
        for (var entry : cells.entrySet()) {
            if (entry.getValue().getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock
                    && (!contacts.observe(world,entry.getKey(),entry.getValue())
                        || !contacts.movable(entry.getKey(),entry.getValue()))) return false;
            split |= contacts.parts(entry.getKey()).length > 1;
        }
        if (split) return connectedParts(cells, first, last, contacts);
        return connected(cells.keySet(), first, last, (p,q) -> contacts.touching(p,cells.get(p),q,cells.get(q)));
    }

    /** A neighbouring beam can connect two halves of one selected brick. Both halves
     * must be reachable through the selection itself, even if the wall is anchored outside. */
    private static boolean connectedParts(java.util.Map<BlockPos,BlockState> cells, BlockPos first,
                                          BlockPos last, BlastStructuralCollapse.Contacts contacts) {
        if (!cells.containsKey(first) || !cells.containsKey(last)) return false;
        record Part(BlockPos pos, com.terminaldetector.drmd.hyrender.core.CellSnapshot cut) {}
        var seen = new java.util.HashMap<BlockPos,Long>();
        var open = new ArrayDeque<Part>();
        var root = contacts.parts(first)[0];
        open.add(new Part(first, root));
        seen.put(first, root == null ? -1L : root.mask());
        while (!open.isEmpty()) {
            var node = open.removeFirst();
            var p = node.pos();
            var material = contacts.material(p, cells.get(p));
            for (var side : FACES) {
                var q = p.offset(side);
                var state = cells.get(q);
                if (state == null) continue;
                long visited = seen.getOrDefault(q, 0L);
                for (var part : contacts.parts(q)) {
                    long mask = part == null ? -1L : part.mask();
                    if ((visited & mask) != 0 || !contacts.touching(material, node.cut(),
                            contacts.material(q,state), part, side.getOffsetX(), side.getOffsetY(), side.getOffsetZ()))
                        continue;
                    visited |= mask;
                    seen.put(q, visited);
                    open.addLast(new Part(q, part));
                }
            }
        }
        return seen.size() == cells.size()
                && seen.entrySet().stream().allMatch(e -> e.getValue() == contacts.occupied(e.getKey()));
    }

    private static boolean connected(Set<BlockPos> cells, BlockPos first, BlockPos last,
                                     java.util.function.BiPredicate<BlockPos,BlockPos> touches) {
        if (!cells.contains(first) || !cells.contains(last)) return false;
        var remaining = new HashSet<>(cells);
        var open = new ArrayDeque<BlockPos>();
        remaining.remove(first);
        open.add(first);
        while (!open.isEmpty() && !remaining.isEmpty()) {
            var p = open.removeFirst();
            for (var side : FACES) {
                var q = p.offset(side);
                if (remaining.contains(q) && touches.test(p,q)) {
                    remaining.remove(q);
                    open.addLast(q);
                }
            }
        }
        return remaining.isEmpty();
    }

    // Super glue is a separate entity and may cover vanilla blocks only. Like Create,
    // test the block centre so a neighbouring glue box touching a face does not veto it.
    static void rejectGlue(ServerWorld world, Set<BlockPos> cells, BlockPos min, BlockPos max) {
        if (!Registries.ENTITY_TYPE.containsId(GLUE)) return;
        var bounds = new Box(min).union(new Box(max));
        // The entity may be indexed by a centre outside the selected section.
        var glue = world.getOtherEntities(null, bounds.expand(16), e ->
            GLUE.equals(Registries.ENTITY_TYPE.getId(e.getType())) && bounds.intersects(e.getBoundingBox()));
        for (var entity : glue)
            if (coversCell(entity.getBoundingBox(), cells))
                throw new IllegalArgumentException("Remove Create super glue before assembly");
    }

    static boolean coversCell(Box box, Set<BlockPos> cells) {
        for (var p : cells)
            if (box.contains(p.getX() + .5, p.getY() + .5, p.getZ() + .5)) return true;
        return false;
    }
}
