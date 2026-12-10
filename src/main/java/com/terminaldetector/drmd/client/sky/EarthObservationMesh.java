package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;

import java.util.Arrays;

/** Surveyed ground silhouettes. A mip with one known child cannot fill its unknown neighbours. */
final class EarthObservationMesh {
    static final int CELL_SIZE = SectionKey.BASE_CELL;

    private final int originX;
    private final int originZ;
    private final int cells;
    private final short[] heights;
    private final int[] colours;

    private EarthObservationMesh(int originX, int originZ, int cells) {
        this.originX = originX;
        this.originZ = originZ;
        this.cells = cells;
        this.heights = new short[cells * cells];
        this.colours = new int[cells * cells];
        Arrays.fill(heights, SurfaceSection.NO_HEIGHT);
    }

    static EarthObservationMesh sample(int originX, int originZ, int cells, int minY, int maxY,
                                       HeightSampler heights, ColourSampler colours) {
        var mesh = new EarthObservationMesh(originX, originZ, cells);
        for (int z = 0; z < cells; z++) {
            int worldZ = originZ + z * CELL_SIZE;
            for (int x = 0; x < cells; x++) {
                int worldX = originX + x * CELL_SIZE;
                short height = heights.height(worldX, worldZ);
                if (height == SurfaceSection.NO_HEIGHT || height < minY || height > maxY) continue;
                int index = z * cells + x;
                mesh.heights[index] = height;
                mesh.colours[index] = colours.colour(worldX, worldZ);
            }
        }
        return mesh;
    }

    boolean sameSurface(EarthObservationMesh other) {
        return originX == other.originX && originZ == other.originZ && cells == other.cells
                && Arrays.equals(heights, other.heights) && Arrays.equals(colours, other.colours);
    }

    void forEachPatch(PatchConsumer consumer) {
        for (int z = 0; z < cells; z++) {
            for (int x = 0; x < cells; x++) {
                int index = z * cells + x;
                if (heights[index] == SurfaceSection.NO_HEIGHT) continue;
                consumer.accept(originX + x * CELL_SIZE, originZ + z * CELL_SIZE, colours[index],
                        cornerHeight(x, z), cornerHeight(x, z + 1), cornerHeight(x + 1, z + 1), cornerHeight(x + 1, z));
            }
        }
    }

    private float cornerHeight(int x, int z) {
        int total = 0;
        int known = 0;
        for (int j = Math.max(0, z - 1); j <= Math.min(cells - 1, z); j++) {
            for (int i = Math.max(0, x - 1); i <= Math.min(cells - 1, x); i++) {
                short height = heights[j * cells + i];
                if (height != SurfaceSection.NO_HEIGHT) {
                    total += height;
                    known++;
                }
            }
        }
        // The caller's patch belongs to this corner, so at least one sample exists.
        return (float) total / known;
    }

    interface HeightSampler {
        short height(int x, int z);
    }

    interface ColourSampler {
        int colour(int x, int z);
    }

    interface PatchConsumer {
        void accept(int x, int z, int rgb, float northwest, float southwest, float southeast, float northeast);
    }
}
