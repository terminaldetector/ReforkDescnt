package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.d6.D6ChunkPos;

import java.util.ArrayList;
import java.util.List;

/** Partitions one visible face around the viewer without walking the entire lunar surface. */
final class LunarFaceHandoff {
    private static final int PATCH_RADIUS = 3;

    private LunarFaceHandoff() {}

    static Window near(Rect face, double eyeU, double eyeV, double normalDistance, double range) {
        double projectedU = clamp(eyeU, face.minU(), face.maxU());
        double projectedV = clamp(eyeV, face.minV(), face.maxV());
        double du = eyeU - projectedU;
        double dv = eyeV - projectedV;
        if (du * du + dv * dv + normalDistance * normalDistance >= range * range) return null;

        int maxU = section(face.maxU() - 1);
        int maxV = section(face.maxV() - 1);
        int centerU = Math.min(section(projectedU), maxU);
        int centerV = Math.min(section(projectedV), maxV);
        return new Window(
                Math.max(section(face.minU()), centerU - PATCH_RADIUS),
                Math.min(maxU, centerU + PATCH_RADIUS),
                Math.max(section(face.minV()), centerV - PATCH_RADIUS),
                Math.min(maxV, centerV + PATCH_RADIUS));
    }

    static List<Rect> fallback(Rect face, Window window, Readiness readiness) {
        int minU = Math.max(face.minU(), D6ChunkPos.chunkToMinBlock(window.firstU()));
        int maxU = Math.min(face.maxU(), D6ChunkPos.chunkToMinBlock(window.lastU() + 1));
        int minV = Math.max(face.minV(), D6ChunkPos.chunkToMinBlock(window.firstV()));
        int maxV = Math.min(face.maxV(), D6ChunkPos.chunkToMinBlock(window.lastV() + 1));
        List<Rect> patches = new ArrayList<>();
        boolean transferred = false;
        for (int v = window.firstV(); v <= window.lastV(); v++) {
            int rowMin = Math.max(minV, D6ChunkPos.chunkToMinBlock(v));
            int rowMax = Math.min(maxV, D6ChunkPos.chunkToMinBlock(v + 1));
            int start = minU;
            for (int u = window.firstU(); u <= window.lastU(); u++) {
                if (!readiness.ready(u, v)) continue;
                append(patches, start, rowMin, Math.min(maxU, D6ChunkPos.chunkToMinBlock(u)), rowMax);
                start = Math.min(maxU, D6ChunkPos.chunkToMinBlock(u + 1));
                transferred = true;
            }
            append(patches, start, rowMin, maxU, rowMax);
        }
        if (!transferred) return List.of(face);

        append(patches, face.minU(), face.minV(), face.maxU(), minV);
        append(patches, face.minU(), maxV, face.maxU(), face.maxV());
        append(patches, face.minU(), minV, minU, maxV);
        append(patches, maxU, minV, face.maxU(), maxV);
        return patches;
    }

    private static int section(double coordinate) {
        return D6ChunkPos.blockToChunk((int) Math.floor(coordinate));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void append(List<Rect> patches, int minU, int minV, int maxU, int maxV) {
        if (minU < maxU && minV < maxV) patches.add(new Rect(minU, minV, maxU, maxV));
    }

    interface Readiness {
        boolean ready(int sectionU, int sectionV);
    }

    record Rect(int minU, int minV, int maxU, int maxV) {}

    record Window(int firstU, int lastU, int firstV, int lastV) {}
}
