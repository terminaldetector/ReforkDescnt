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
    private static final LoadingCache<HybridMesh.Neighbourhood, List<HybridMesh.Face>> CACHE =
            CacheBuilder.newBuilder().maximumWeight(16384)
                    .weigher((HybridMesh.Neighbourhood key, List<HybridMesh.Face> faces) -> 4 + faces.size())
                    .build(CacheLoader.from(key -> new HybridMesh(key).faces()));

    private TerrainPatches() {}
    static List<HybridMesh.Face> faces(HybridMesh.Neighbourhood key) {
        // Unique, high-entropy bores should not evict recurring forest and hill surfaces.
        var self = key.at(0,0,0);
        if (!self.organic() || self.mask() != -1L || !self.bores().isEmpty()) return new HybridMesh(key).faces();
        return CACHE.getUnchecked(key);
    }
    static void clear() { CACHE.invalidateAll(); }
}
