package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.EarthSurfaceWindow;
import com.terminaldetector.drmd.client.planet.SurveyPatch;
import com.terminaldetector.drmd.world.store.SurfaceRelief;
import com.terminaldetector.drmd.world.store.SurfaceSection;

import java.util.Arrays;
import java.util.BitSet;

/** Surveyed ground silhouettes. A mip with one known child cannot fill its unknown neighbours. */
final class EarthObservationMesh {
    static final int CELL_SIZE = SectionKey.BASE_CELL;

    private final int originX;
    private final int originZ;
    private final int cells;
    private final float[] heights;
    private final int[] colours;
    private long[] details;
    private final float[] corners;
    private final BitSet candidates = new BitSet();

    private EarthObservationMesh(int originX, int originZ, int cells) {
        this.originX = originX;
        this.originZ = originZ;
        this.cells = cells;
        this.heights = new float[cells * cells];
        this.colours = new int[cells * cells];
        this.corners = new float[(cells+1)*(cells+1)];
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
        // Compute shared rims once on the worker. Moving the priority centre later
        // needs only the immutable candidate set, no new observations or rim scans.
        for (int z=0;z<=cells;z++) for (int x=0;x<=cells;x++)
            mesh.corners[z*(cells+1)+x] = mesh.measureCorner(x,z);
        mesh.forEachPatch((x,z,rgb,nw,sw,se,ne) -> {
            if (outsideSurvey(x,z)) return;
            int index=(z-originZ)/CELL_SIZE*cells+(x-originX)/CELL_SIZE;
            long profile=mesh.details==null?0:mesh.details[index];
            if (profile!=0 || Math.min(Math.min(nw,ne),Math.min(sw,se))-mesh.heights[index]>=.25f)
                mesh.candidates.set(index);
        });
        return mesh;
    }

    /** Cells entirely beyond the alpha cutoff cannot consume the orbital budget. */
    private static boolean outsideSurvey(int x,int z) {
        int dx=Math.max(0,Math.max(x,-x-CELL_SIZE)), dz=Math.max(0,Math.max(z,-z-CELL_SIZE));
        return (long)dx*dx+(long)dz*dz >= (long)EarthSurfaceWindow.RADIUS*EarthSurfaceWindow.RADIUS;
    }

    static final class DetailPlan {
        private static final double MOVE_DISTANCE = 4 * CELL_SIZE;
        private final BitSet selected;
        private final double eyeX, eyeZ;
        private final boolean limited;

        private DetailPlan(BitSet selected,double eyeX,double eyeZ,boolean limited) {
            this.selected=selected;
            this.eyeX=eyeX;
            this.eyeZ=eyeZ;
            this.limited=limited;
        }

        boolean needsMove(double x,double z) {
            double dx=x-eyeX, dz=z-eyeZ;
            return limited && dx*dx+dz*dz >= MOVE_DISTANCE*MOVE_DISTANCE;
        }

        boolean sameSelection(DetailPlan other) { return selected.equals(other.selected); }
    }

    /** The projected eye in Earth coordinates selects the closest measured cells.
     * Round to the block and use a world-space tie breaker, independent of camera
     * roll, render order, and arrival order of the section packets. */
    DetailPlan detailPlan(double eyeX,double eyeZ) {
        return detailPlan(eyeX,eyeZ,null);
    }

    DetailPlan detailPlan(double eyeX,double eyeZ,DetailPlan previous) {
        int count=candidates.cardinality();
        if (count<=SurveyPatch.MAX_DETAILED) return new DetailPlan(candidates,eyeX,eyeZ,false);
        // Terrain packets must not bypass the movement threshold. Re-rank any
        // newly measured pits around the same point until the pilot has moved.
        if (previous!=null && previous.limited && !previous.needsMove(eyeX,eyeZ)) {
            eyeX=previous.eyeX;
            eyeZ=previous.eyeZ;
        }
        long[] rank=new long[count];
        int bits=Integer.SIZE-Integer.numberOfLeadingZeros(heights.length-1);
        int used=0;
        long ex=Math.round(eyeX), ez=Math.round(eyeZ);
        for (int i=candidates.nextSetBit(0);i>=0;i=candidates.nextSetBit(i+1)) {
            int x=originX+(i%cells)*CELL_SIZE+CELL_SIZE/2;
            int z=originZ+(i/cells)*CELL_SIZE+CELL_SIZE/2;
            long dx=x-ex,dz=z-ez;
            // Eye <= 65536, radius 1024 and 128x128 cells. The 34 distance
            // bits, eight tie bits and fourteen index bits fit in a signed long.
            int tie=((x*0x9e3779b9) ^ (z*0x85ebca6b)) >>> 24;
            rank[used++]=(((dx*dx+dz*dz)<<8 | tie)<<bits) | i;
        }
        Arrays.sort(rank);
        BitSet selected=new BitSet(heights.length);
        int mask=(1<<bits)-1;
        for (int i=0;i<SurveyPatch.MAX_DETAILED;i++) selected.set((int)rank[i]&mask);
        return new DetailPlan(selected,eyeX,eyeZ,true);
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
                int corner=z*(cells+1)+x;
                consumer.accept(originX + x * CELL_SIZE, originZ + z * CELL_SIZE, colours[index],
                        corners[corner],corners[corner+cells+1],corners[corner+cells+2],corners[corner+1]);
            }
        }
    }

    /** Match the measured quarter centres and shading when the ground view hands off.
     * Dense excavation fields retain the cheaper centre fan after the shared detail budget. */
    void forEachFacet(FacetConsumer consumer) {
        forEachFacet(detailPlan(0,0),consumer);
    }

    void forEachFacet(DetailPlan plan,FacetConsumer consumer) {
        double[] patch = new double[16];
        forEachPatch((x, z, rgb, nw, sw, se, ne) -> {
            if (outsideSurvey(x,z)) return;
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
            if (plan.selected.get(index)) {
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

    private float measureCorner(int x, int z) {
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
        return known == 0 ? SurfaceSection.NO_HEIGHT : total / known;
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
