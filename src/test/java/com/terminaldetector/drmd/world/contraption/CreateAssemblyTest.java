package com.terminaldetector.drmd.world.contraption;

import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.terminaldetector.drmd.world.contraption.CreateAssembly.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class CreateAssemblyTest {
    @Test void structuralPaletteRequiresDryStatelessMaterials() {
        for (String path : Set.of("andesite_casing", "brass_casing", "metal_girder", "brass_block",
                "framed_glass_pane", "cut_limestone_brick_stairs", "waxed_oxidized_copper_shingles")) {
            var id = Identifier.of("create", path);
            assertEquals(MATERIAL, CreateAssembly.classify(id, false, false), path);
            assertEquals(PROTECTED, CreateAssembly.classify(id, true, false), path);
            assertEquals(PROTECTED, CreateAssembly.classify(id, false, true), path);
        }
    }

    @Test void machinesCannotQualifyEvenWithoutBlockEntitiesOrWithMisleadingNames() {
        for (String path : Set.of("mechanical_bearing", "shaft", "metal_girder_encased_shaft",
                "linear_chassis", "copycat_panel", "fluid_tank", "item_vault", "unknown_casing",
                "track", "andesite_encased_cogwheel", "railway_door", "future_block"))
            assertEquals(PROTECTED, CreateAssembly.classify(Identifier.of("create", path), false, false), path);
        assertEquals(OTHER, CreateAssembly.classify(Identifier.of("minecraft","iron_block"), false, false));
        assertEquals(OTHER, CreateAssembly.classify(Identifier.of("drmd","mechanical_bearing"), false, false));
    }

    @Test void manualSelectionRequiresBothCornersAndRejectsDisconnectedBycatch() {
        var a = new BlockPos(6, 70_000, -3);
        var b = a.east().up();
        assertTrue(CreateAssembly.connected(Set.of(a), a, a));
        assertTrue(CreateAssembly.connected(Set.of(a, a.east(), b), a, b));
        assertFalse(CreateAssembly.connected(Set.of(a, b), a, b));
        assertFalse(CreateAssembly.connected(Set.of(a, a.east(), b, b.south(2)), a, b));
        assertFalse(CreateAssembly.connected(Set.of(a.east(), b), a, b));
        assertFalse(CreateAssembly.connected(Set.of(a, a.east()), a, b));
    }

    @Test void glueCanCoverVanillaOrSparseSelectionsWithoutCapturingNeighbours() {
        var origin = new BlockPos(-6, 70_000, 14);
        var box = new Box(origin).union(new Box(origin.east()));
        assertTrue(CreateAssembly.coversCell(box, Set.of(origin.east(), origin.up())));
        assertFalse(CreateAssembly.coversCell(box, Set.of(origin.west(), origin.east(2), origin.up())));
    }
}
