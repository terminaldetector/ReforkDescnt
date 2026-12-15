package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkSection;

import java.util.HashMap;

/** Three sampled planes through the pilot, in world coordinates. Missing native cubes stay unknown. */
final class LocalTerrainSections {
    static final int SIDE = 17;
    static final int STEP = 2;
    static final int UNKNOWN = 0xff29313d;
    static final int AIR = 0xff07131b;
    enum Plane { XZ, XY, ZY }

    private final int[][] colors = new int[Plane.values().length][SIDE * SIDE];
    private final boolean[] terrain = new boolean[Plane.values().length];
    boolean hasTerrain(Plane plane) { return terrain[plane.ordinal()]; }

    private final BlockPos[] centers = new BlockPos[Plane.values().length];
    private ClientWorld world;
    private long lastTick = Long.MIN_VALUE;
    private int nextPlane;

    void clear() {
        world = null;
        java.util.Arrays.fill(centers, null);
        java.util.Arrays.fill(terrain, false);
        lastTick = Long.MIN_VALUE;
        nextPlane = 0;
    }

    /** At most one 17×17 section per client tick, shared by both map views. */
    void update(ClientWorld current, BlockPos center, boolean allPlanes) {
        if (world != current) {
            clear();
            world = current;
        }
        long tick = world.getTime();
        if (tick == lastTick) return;
        lastTick = tick;
        Plane plane = allPlanes ? PLANES[nextPlane] : Plane.XZ;
        nextPlane = allPlanes ? (nextPlane + 1) % PLANES.length : 0;
        var origin = center.toImmutable();
        centers[plane.ordinal()] = origin;
        var sections = new HashMap<D6ChunkPos, ChunkSection>(12);
        var pos = new BlockPos.Mutable();
        int[] pixels = colors[plane.ordinal()];
        terrain[plane.ordinal()] = false;
        int lastX = Integer.MIN_VALUE, lastY = 0, lastZ = 0;
        ChunkSection section = null;
        for (int v = 0; v < SIDE; v++) {
            for (int u = 0; u < SIDE; u++) {
                samplePosition(plane, origin, u, v, pos);
                int cx = pos.getX() >> 4, cy = pos.getY() >> 4, cz = pos.getZ() >> 4;
                if (cx != lastX || cy != lastY || cz != lastZ) {
                    var cube = new D6ChunkPos(cx, cy, cz);
                    if (!sections.containsKey(cube)) sections.put(cube, loadedSection(world, cube));
                    section = sections.get(cube);
                    lastX = cx;
                    lastY = cy;
                    lastZ = cz;
                }
                int color = UNKNOWN;
                if (section != null) {
                    var state = section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
                    int rgb = state.isAir() ? 0 : state.getMapColor(world, pos).color;
                    color = state.isAir() ? AIR : (rgb == 0 ? 0xff777777 : 0xff000000 | rgb);
                }
                if (color != AIR && color != UNKNOWN) terrain[plane.ordinal()] = true;
                pixels[v * SIDE + u] = color;
            }
        }
    }

    private static final Plane[] PLANES = Plane.values();

    private static ChunkSection loadedSection(ClientWorld world, D6ChunkPos cube) {
        if (!CubicAvailability.available(world, cube)) return null;
        var column = CubicAvailability.loadedColumn(world, cube.x(), cube.z());
        return column == null ? null : column.getSection(world.getSectionIndex(cube.minBlockY()));
    }

    static void samplePosition(Plane plane, BlockPos origin, int u, int v, BlockPos.Mutable out) {
        int horizontal = (u - SIDE / 2) * STEP;
        int vertical = (v - SIDE / 2) * STEP;
        switch (plane) {
            case XZ -> out.set(origin.getX() + horizontal, origin.getY(), origin.getZ() + vertical);
            case XY -> out.set(origin.getX() + horizontal, origin.getY() - vertical, origin.getZ());
            case ZY -> out.set(origin.getX(), origin.getY() - vertical, origin.getZ() + horizontal);
        }
    }

    /** Reproject a retained sample about the live player. A different parallel plane is unknown. */
    int color(Plane plane, int x, int y, int z) {
        BlockPos center = centers[plane.ordinal()];
        if (center == null) return UNKNOWN;
        int dx = x - center.getX(), dy = y - center.getY(), dz = z - center.getZ();
        int index = sampleIndex(plane, dx, dy, dz);
        return index < 0 ? UNKNOWN : colors[plane.ordinal()][index];
    }

    static int sampleIndex(Plane plane, int dx, int dy, int dz) {
        int normal = switch (plane) { case XZ -> dy; case XY -> dz; case ZY -> dx; };
        if (normal != 0) return -1;
        int u = Math.floorDiv((plane == Plane.ZY ? dz : dx) + STEP / 2, STEP) + SIDE / 2;
        int v = Math.floorDiv((plane == Plane.XZ ? dz : -dy) + STEP / 2, STEP) + SIDE / 2;
        return u < 0 || u >= SIDE || v < 0 || v >= SIDE ? -1 : v * SIDE + u;
    }
}
