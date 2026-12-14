package com.terminaldetector.drmd.client.render.terrain;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import java.util.List;

/** Content-addressed local geometry only. The key includes the actual halo (cuts,
 * relief, axes, opacity and bore projection). No world, chunk, light, tint, atlas
 * or position is retained. Material edits select a new key on the next bake. */
final class TerrainPatches {
    record Patch(List<HybridMesh.Face> faces, HybridLighting.Facet[] shading) {
        HybridLighting.Facet at(int index) { return shading == null ? null : shading[index]; }
    }

    private static final LoadingCache<HybridMesh.Neighbourhood, Patch> CACHE =
            CacheBuilder.newBuilder().maximumWeight(16384)
                    .weigher((HybridMesh.Neighbourhood key, Patch patch) -> 4 + 2 * patch.faces().size())
                    .build(CacheLoader.from(TerrainPatches::prepare));

    private TerrainPatches() {}

    private static Patch prepare(HybridMesh.Neighbourhood key) {
        var faces = new HybridMesh(key).faces();
        var shading = new HybridLighting.Facet[faces.size()];
        for (int i = 0; i < shading.length; i++) shading[i] = HybridLighting.Facet.prepare(faces.get(i));
        return new Patch(faces, shading);
    }

    static Patch lookup(HybridMesh.Neighbourhood key) {
        // Unique, high-entropy bores should not evict recurring forest and hill surfaces.
        var self = key.at(0,0,0);
        if (!self.organic() || self.mask() != -1L || !self.bores().isEmpty())
            return new Patch(new HybridMesh(key).faces(), null);
        return CACHE.getUnchecked(key);
    }
    static void clear() { CACHE.invalidateAll(); }
}
