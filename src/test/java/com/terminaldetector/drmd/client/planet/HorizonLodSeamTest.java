package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.planet.PlanetMap;
import com.terminaldetector.drmd.world.gen2.MacroEntry;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HorizonLodSeamTest {
    @Test
    void nativeFallbackOnlyDrawsMeasuredGroundAndRetainsItsRealHeight() {
        var client = PlanetClientState.INSTANCE;
        client.clear();
        try {
            double eye = 400;
            var empty = PlanetSurfaceMesh.build(714, 0, eye, 0, 0, 350, Set.of(), List.of(), true);
            assertEquals(0, empty.quads);
            var section = new SurfaceSection();
            section.set(0, 0, -26, 0x112233);
            client.acceptSection(SectionKey.of(0, 0, 0), section.toBytes());
            var actual = PlanetSurfaceMesh.build(714, 0, eye, 0, 0, 350, Set.of(), List.of(), true);
            assertEquals(1, actual.quads, "unobserved neighbouring cells may not inherit their neighbour's height");
            assertEquals(0xff112233, actual.colours[0]);
            for (int vertex = 0; vertex < 4; vertex++) {
                assertEquals(-26, actual.positions[vertex * 3 + 1] + eye);
            }
        } finally {
            client.clear();
        }
    }

    @Test
    void terrainCoversTheVisibleDiscOnceAndSharesEveryCoarseEdge() {
        long seed = 714;
        double eyeX = -541.75, eyeY = 1800, eyeZ = 211.25;
        double radius = HorizonProjection.MAX_TRUE_RADIUS;
        var plan = HorizonGrid.plan(0, radius, eyeY - PlanetMap.height(seed, eyeX, eyeZ));
        var mesh = PlanetSurfaceMesh.build(seed, eyeX, eyeY, eyeZ, 0, 350, Set.of(), List.of());
        int unit = HorizonGrid.MIN_CELL;
        var total = plan.bounds(plan.rings() - 1, eyeX, eyeZ, 64);
        int width = (total.maxX() - total.minX()) / unit;
        int height = (total.maxZ() - total.minZ()) / unit;
        int[] owners = new int[width * height];
        Arrays.fill(owners, -1);

        for (int index = 0; index < mesh.quads; index++) {
            int i = index * 12;
            int west = Math.round((float) (mesh.positions[i] + eyeX));
            int north = Math.round((float) (mesh.positions[i + 2] + eyeZ));
            int east = Math.round((float) (mesh.positions[i + 6] + eyeX));
            int south = Math.round((float) (mesh.positions[i + 8] + eyeZ));
            for (int z = north; z < south; z += unit) {
                for (int x = west; x < east; x += unit) {
                    int tile = tileIndex(total, width, x, z);
                    assertEquals(-1, owners[tile], "a tile has two backdrop faces");
                    owners[tile] = i;
                }
            }
        }
        // The visible disc includes any eye within the allowed 64-block movement before rebuild.
        double coverageRadius = radius + 64;
        for (int z = total.minZ(); z < total.maxZ(); z += unit) {
            for (int x = total.minX(); x < total.maxX(); x += unit) {
                double dx = x + unit / 2.0 - eyeX;
                double dz = z + unit / 2.0 - eyeZ;
                if (dx * dx + dz * dz < coverageRadius * coverageRadius) {
                    assertTrue(owners[tileIndex(total, width, x, z)] >= 0, "a visible tile has no backdrop");
                }
            }
        }

        int checked = 0;
        int curved = 0;
        for (int ring = 0; ring < plan.rings() - 1; ring++) {
            if (plan.cells()[ring] == plan.cells()[ring + 1]) continue;
            var bounds = plan.bounds(ring, eyeX, eyeZ, 64);
            for (int z = bounds.minZ() + unit; z < bounds.maxZ(); z += unit) {
                int x = bounds.maxX();
                int fine = owners[tileIndex(total, width, x - unit, z)];
                int coarse = owners[tileIndex(total, width, x, z)];
                double fineHeight = edgeHeight(mesh, fine, 3, 6, 2, z);
                double coarseHeight = edgeHeight(mesh, coarse, 0, 9, 2, z);
                assertEquals(coarseHeight, fineHeight, 2e-4, "east transition must share the same physical edge");
                if (Math.abs(mesh.positions[coarse + 1] - mesh.positions[coarse + 10]) > .01) curved++;
                checked++;

                x = bounds.minX();
                fine = owners[tileIndex(total, width, x, z)];
                coarse = owners[tileIndex(total, width, x - unit, z)];
                assertEquals(edgeHeight(mesh, coarse, 3, 6, 2, z), edgeHeight(mesh, fine, 0, 9, 2, z), 2e-4,
                        "west transition must share the same physical edge");
            }
            for (int x = bounds.minX() + unit; x < bounds.maxX(); x += unit) {
                int south = bounds.maxZ();
                int fine = owners[tileIndex(total, width, x, south - unit)];
                int coarse = owners[tileIndex(total, width, x, south)];
                assertEquals(edgeHeight(mesh, coarse, 0, 3, 0, x), edgeHeight(mesh, fine, 9, 6, 0, x), 2e-4,
                        "south transition must share the same physical edge");

                int north = bounds.minZ();
                fine = owners[tileIndex(total, width, x, north)];
                coarse = owners[tileIndex(total, width, x, north - unit)];
                assertEquals(edgeHeight(mesh, coarse, 9, 6, 0, x), edgeHeight(mesh, fine, 0, 3, 0, x), 2e-4,
                        "north transition must share the same physical edge");
            }
        }
        assertTrue(checked > 100 && curved > 10, "the test must traverse actual non-flat LOD joins");
    }

    @Test
    void aDenseLandmarkCataloguePreservesGroundAndAllParallelFaceData() {
        var marks = IntStream.range(0, 96)
                .mapToObj(i -> new HorizonLandmark(i * 32, 64, -128, 16, 40, 16, 0xaabbcc, MacroEntry.Kind.MEGACITY))
                .toList();
        var ground = PlanetSurfaceMesh.build(714, 0, 550, 0, 0, 350, Set.of(), List.of());
        var mesh = PlanetSurfaceMesh.build(714, 0, 550, 0, 0, 350, Set.of(), marks);
        assertEquals(ground.quads + marks.size() * 30, mesh.quads);
        assertEquals(mesh.quads * 12, mesh.positions.length);
        assertEquals(mesh.quads, mesh.colours.length);
        assertEquals(mesh.quads, mesh.orbitalMasks.length);
        assertEquals(-1, Arrays.mismatch(ground.positions, 0, ground.positions.length,
                mesh.positions, 0, ground.positions.length));
        assertEquals(-1, Arrays.mismatch(ground.colours, 0, ground.quads, mesh.colours, 0, ground.quads));
        assertEquals(0xffaabbcc, mesh.colours[mesh.quads - 5]);
        assertEquals(-1, mesh.orbitalMasks[mesh.quads - 1]);
    }

    private static int tileIndex(HorizonGrid.Bounds total, int width, int x, int z) {
        return ((z - total.minZ()) / HorizonGrid.MIN_CELL) * width
                + (x - total.minX()) / HorizonGrid.MIN_CELL;
    }

    private static double edgeHeight(PlanetSurfaceMesh mesh, int i, int a, int b, int axis, int coordinate) {
        double origin = axis == 0 ? mesh.originX : mesh.originZ;
        double min = mesh.positions[i + a + axis] + origin;
        double max = mesh.positions[i + b + axis] + origin;
        double t = (coordinate - min) / (max - min);
        return mesh.positions[i + a + 1] * (1 - t) + mesh.positions[i + b + 1] * t;
    }
}
