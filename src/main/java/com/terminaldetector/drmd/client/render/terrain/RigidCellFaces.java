package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.hyrender.render.QuarterFaces;
import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Render-thread mesh fallback for isolated, unwarped masks. Across all 2^64 masks
 * there are only 6 directions * 4 slices * 10 horizontal * 10 vertical intervals.
 * Cache the actual 2400 possible rectangles independently from the masks that use
 * them. Neither table contains sprites, transforms, light values or world references.
 */
final class RigidCellFaces {
    // A four-cell line has at most two exposed faces of one orientation.
    private static final int MAX_FACES = 6 * 16 * 2;
    // Sparse ID: direction and slice, then the first and last bit of the rectangle.
    private final HybridMesh.Face[] rectangles = new HybridMesh.Face[6 * 4 * 16 * 16];
    private final Long2ObjectLinkedOpenHashMap<Batch> masks;
    private final int capacity;

    RigidCellFaces(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("positive mask capacity required");
        this.capacity = capacity;
        masks = new Long2ObjectLinkedOpenHashMap<>(capacity);
    }

    private final class Batch extends AbstractList<HybridMesh.Face> {
        final short[] ids = new short[MAX_FACES];
        int count;

        @Override public int size() { return count; }
        @Override public HybridMesh.Face get(int i) {
            return rectangles[ids[Objects.checkIndex(i, count)]];
        }
    }

    /** Borrowed until the next lookup. Only synchronous vertex emission may use the returned list. */
    List<HybridMesh.Face> borrow(long mask) {
        var batch = masks.getAndMoveToFirst(mask);
        if (batch != null) return batch;
        batch = masks.size() == capacity ? masks.removeLast() : new Batch();
        int count = 0;
        boolean needsBake = false;
        for (int direction = 0; direction < 6; direction++) {
            // The direct pass traces only this cell. Neighbour occlusion would change the silhouette.
            long exposed = QuarterFaces.exposed(mask, 0, direction);
            if (exposed == 0) continue;
            for (int slice = 0; slice < 4; slice++) {
                int visible = QuarterFaces.slice(exposed, direction, slice);
                while (visible != 0) {
                    int rect = QuarterFaces.rectangle(visible);
                    int first = Integer.numberOfTrailingZeros(rect);
                    int last = 31 - Integer.numberOfLeadingZeros(rect);
                    int id = (direction * 4 + slice) * 256 + first * 16 + last;
                    batch.ids[count++] = (short)id;
                    needsBake |= rectangles[id] == null;
                    visible ^= rect;
                }
            }
        }
        batch.count = count;
        if (needsBake) bakeMissing(mask, batch);
        masks.putAndMoveToFirst(mask, batch);
        return batch;
    }

    private void bakeMissing(long mask, Batch batch) {
        // Use HybridMesh's canonical order, winding and texture coordinates. A mask
        // eviction alone can never force another bake of a known rectangle.
        var cells = new ArrayList<>(Collections.nCopies(27, HybridMesh.Block.AIR));
        cells.set(13, new HybridMesh.Block(mask, false, true, true, List.of(), HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE, true));
        var faces = new HybridMesh(new HybridMesh.Neighbourhood(cells)).faces();
        if (faces.size() != batch.count) throw new IllegalStateException("Rigid rectangle count mismatch");
        for (int i = 0; i < batch.count; i++) {
            int id = batch.ids[i];
            if (rectangles[id] == null) rectangles[id] = faces.get(i);
        }
    }
}
