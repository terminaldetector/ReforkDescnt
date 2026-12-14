package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.client.planet.SurveyPatch;
import com.terminaldetector.drmd.world.store.SurfaceRelief;
import com.terminaldetector.drmd.world.store.SurfaceSection;

import java.util.Arrays;

/** Surveyed ground silhouettes. A mip with one known child cannot fill its unknown neighbours. */
final class EarthObservationMesh {
    static final int CELL_SIZE = SectionKey.BASE_CELL;

    private final int originX;
    private final int originZ;
    private final int cells;
    private final float[] heights;
    private final int[] colours;
    private long[] details;

    private EarthObservationMesh(int originX, int originZ, int cells) {
        this.originX = originX;
        this.originZ = originZ;
        this.cells = cells;
        this.heights = new float[cells * cells];
        this.colours = new int[cells * cells];
        Arrays.fill(heights, SurfaceSection.NO_HEIGHT);
    }

    static EarthObservationMesh sample(int originX, int originZ, int cells, int minY, int maxY,
                                       HeightSampler heights, ColourSampler colours) {
        return sample(originX, originZ, cells, minY, maxY, heights, colours, (x, z) -> 0);
    }

    static EarthObservationMesh sample(int originX, int originZ, int cells, int minY, int maxY,
                                       HeightSampler heights, ColourSampler colours, DetailSampler details) {
        var mesh = new EarthObservationMesh(originX, originZ, cells);
        for (int z = 0; z < cells; z++) {
            int worldZ = originZ + z * CELL_SIZE;
            for (int x = 0; x < cells; x++) {
                int worldX = originX + x * CELL_SIZE;
                float height = heights.height(worldX, worldZ);
                if (height == SurfaceSection.NO_HEIGHT || height < minY || height > maxY) continue;
                int index = z * cells + x;
                long detail = details.relief(worldX, worldZ);
                if (detail != 0) {
                    if (mesh.details == null) mesh.details = new long[cells * cells];
                    mesh.details[index] = detail;
                }
                mesh.heights[index] = height - SurfaceRelief.mean(detail);
                mesh.colours[index] = colours.colour(worldX, worldZ);
            }
        }
        return mesh;
    }

    boolean sameSurface(EarthObservationMesh other) {
        return originX == other.originX && originZ == other.originZ && cells == other.cells
                && Arrays.equals(heights, other.heights) && Arrays.equals(colours, other.colours)
                && Arrays.equals(details, other.details);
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

    /** Match the measured quarter centres and shading when the ground view hands off.
     * Dense excavation fields retain the cheaper centre fan after the shared detail budget. */
    void forEachFacet(FacetConsumer consumer) {
        double[] patch = new double[16];
        int[] remaining = {SurveyPatch.MAX_DETAILED};
        forEachPatch((x, z, rgb, nw, sw, se, ne) -> {
            int index = (z - originZ) / CELL_SIZE * cells + (x - originX) / CELL_SIZE;
            long relief = details == null ? 0 : details[index];
            // A deep excavation can replace the entire chunk top, leaving no micro-relief.
            // Averaging only the four rim vertices would fill most of that crater back in.
            float lowRim = Math.min(Math.min(nw,ne), Math.min(sw,se));
            float depth = lowRim - (heights[index] + SurfaceRelief.mean(relief));
            if (relief == 0 && depth < .25f) {
                consumer.accept(x, z, CELL_SIZE, CELL_SIZE, rgb, nw, sw, se, ne);
                return;
            }
            float walls = depth < .25f ? 0f : Math.min(CELL_SIZE, depth) * 16f;
            if (remaining[0] > 0) {
                remaining[0]--;
                SurveyPatch.fill(patch,nw,ne,se,sw,heights[index],relief,false);
                int base = SurfaceRelief.shade(rgb,walls);
                for (int row=0;row<3;row++) {
                    int z0=SurveyPatch.offset(CELL_SIZE,row), z1=SurveyPatch.offset(CELL_SIZE,row+1);
                    for (int col=0;col<3;col++) {
                        int x0=SurveyPatch.offset(CELL_SIZE,col), x1=SurveyPatch.offset(CELL_SIZE,col+1);
                        int i=row*4+col;
                        consumer.accept(x+x0,z+z0,x1-x0,z1-z0,SurveyPatch.colour(base,relief,col,row),
                                (float)patch[i],(float)patch[i+4],(float)patch[i+5],(float)patch[i+1]);
                    }
                }
                return;
            }
            int half = CELL_SIZE / 2;
            float n = (nw + ne) * .5f, s = (sw + se) * .5f;
            float w = (nw + sw) * .5f, e = (ne + se) * .5f;
            float middle = heights[index];
            consumer.accept(x, z, half, half, SurfaceRelief.shade(rgb, walls + SurfaceRelief.units(relief, 0)), nw, w, middle, n);
            consumer.accept(x + half, z, half, half, SurfaceRelief.shade(rgb, walls + SurfaceRelief.units(relief, 1)), n, middle, e, ne);
            consumer.accept(x, z + half, half, half, SurfaceRelief.shade(rgb, walls + SurfaceRelief.units(relief, 2)), w, sw, s, middle);
            consumer.accept(x + half, z + half, half, half, SurfaceRelief.shade(rgb, walls + SurfaceRelief.units(relief, 3)), middle, s, se, e);
        });
    }

    interface DetailSampler { long relief(int x, int z); }

    interface FacetConsumer {
        void accept(int x, int z, int width, int depth, int rgb, float nw, float sw, float se, float ne);
    }

    private float cornerHeight(int x, int z) {
        float total = 0;
        int known = 0;
        for (int j = Math.max(0, z - 1); j <= Math.min(cells - 1, z); j++) {
            for (int i = Math.max(0, x - 1); i <= Math.min(cells - 1, x); i++) {
                float height = heights[j * cells + i];
                if (height != SurfaceSection.NO_HEIGHT) {
                    total += height;
                    known++;
                }
            }
        }
        // The caller's patch belongs to this corner, so at least one sample exists.
        return total / known;
    }

    interface HeightSampler {
        float height(int x, int z);
    }

    interface ColourSampler {
        int colour(int x, int z);
    }

    interface PatchConsumer {
        void accept(int x, int z, int rgb, float northwest, float southwest, float southeast, float northeast);
    }
}
