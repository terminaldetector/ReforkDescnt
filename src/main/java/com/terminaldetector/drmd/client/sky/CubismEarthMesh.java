package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;

import java.util.concurrent.CancellationException;

/**
 * Distant Earth, adapted from CoolpickB/Cubism's PlanetMap and PlanetView (MIT).
 * Six generator-sampled charts share one spherical surface. The chart borders
 * resolve to the same samples before emission, including the eight triple corners.
 * No client, chunks, GL state or mutable world data are needed on the build thread.
 */
public final class CubismEarthMesh {
    public static final int CELLS = 96;
    private static final int HALF = CELLS / 2;
    private static final int QUADS = 6 * CELLS * CELLS;
    private final float[] positions = new float[QUADS * 4 * 3];
    private final int[] colours = new int[QUADS * 4];

    private CubismEarthMesh() {}

    /** Read-only packed XYZ, relative to the planet centre. Outward CCW quads in +X,-X,+Y,-Y,+Z,-Z order. */
    public float[] positions() { return positions; }

    /** Read-only 0xRRGGBB, one per emitted vertex. Solar illumination is left to the renderer. */
    public int[] colours() { return colours; }

    public static CubismEarthMesh build(PlanetScale scale, long salt) {
        var mesh = new CubismEarthMesh();
        // Closed quad surface: E = 2F and V = F + 2. Store first output offset + 1.
        int[] first = new int[QUADS + 2];
        int vertex = 0;
        for (int face = 0; face < 6; face++) {
            for (int v = -HALF; v < HALF; v++) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                for (int u = -HALF; u < HALF; u++) {
                    mesh.emit(scale, salt, first, vertex++, face, u, v);
                    mesh.emit(scale, salt, first, vertex++, face, u + 1, v);
                    mesh.emit(scale, salt, first, vertex++, face, u + 1, v + 1);
                    mesh.emit(scale, salt, first, vertex++, face, u, v + 1);
                }
            }
        }
        return mesh;
    }

    private void emit(PlanetScale scale, long salt, int[] first, int vertex, int face, int u, int v) {
        // U cross V points outwards. Swapping U and V reverses the negative faces.
        int x, y, z;
        switch (face) {
            case 0 -> { x = HALF;  y = u;     z = v; }
            case 1 -> { x = -HALF; y = v;     z = u; }
            case 2 -> { x = v;     y = HALF;  z = u; }
            case 3 -> { x = u;     y = -HALF; z = v; }
            case 4 -> { x = u;     y = v;     z = HALF; }
            default -> { x = v;    y = u;     z = -HALF; }
        }
        int key = index(x + HALF, y + HALF, z + HALF);
        int original = first[key] - 1;
        int at = vertex * 3;
        if (original >= 0) {
            System.arraycopy(positions, original * 3, positions, at, 3);
            colours[vertex] = colours[original];
            return;
        }
        first[key] = vertex + 1;

        // Spherified cube projection reduces the area imbalance near face corners.
        double a = x / (double) HALF, b = y / (double) HALF, c = z / (double) HALF;
        double nx = a * stretch(b*b, c*c);
        double ny = b * stretch(c*c, a*a);
        double nz = c * stretch(a*a, b*b);
        sample(scale,salt,nx,ny,nz,positions,colours,vertex);
    }

    static void sample(PlanetScale scale, long salt, double nx, double ny, double nz,
                       float[] positions, int[] colours, int vertex) {
        int at = vertex * 3;
        double radius = scale.earthRadius();
        double height = PlanetCoast.height(scale, radius * nx, scale.earthCenterY() + radius * ny,
                radius * nz, 0, salt);
        double top = radius + Math.max(-PlanetCoast.SEA_DEPTH, height);
        positions[at] = (float) (nx * top);
        positions[at + 1] = (float) (ny * top);
        positions[at + 2] = (float) (nz * top);
        colours[vertex] = PlanetCoast.polarTint(scale, salt, radius*nx, ny, radius*nz,
                height, surfaceColour(height, ny > 0));
    }

    // Pack X planes first, then Y without X edges, then Z without either pair of edges.
    private static int index(int x, int y, int z) {
        int side = CELLS + 1, inner = CELLS - 1;
        if (x == 0 || x == CELLS) return ((x == 0 ? 0 : side) + y) * side + z;
        int base = 2 * side * side;
        if (y == 0 || y == CELLS) return base + ((y == 0 ? 0 : inner) + x - 1) * side + z;
        return base + 2 * inner * side + ((z == 0 ? 0 : inner) + x - 1) * inner + y - 1;
    }

    private static double stretch(double p, double q) {
        return Math.sqrt(1 - .5 * (p + q) + p * q / 3);
    }

    private static int surfaceColour(double h, boolean grassy) {
        // Match PlanetCoast.material. Underwater relief changes tint, not the water level.
        if (h < -PlanetCoast.SEA_DEPTH)
            return mix(0x359ca7, 0x103662, Math.sqrt(Math.min(1, (-h - PlanetCoast.SEA_DEPTH) / 33)));
        if (h <= 1.5) return 0xd2c18c;
        if (h > 27) return mix(0x797a77, 0xb8b6ae, (h - 27) / 9);
        double slope = (h - 1.5) / 25.5;
        return grassy ? mix(0x739d51, 0x355c43, slope) : mix(0xb68a5e, 0x78553d, slope);
    }

    private static int mix(int a, int b, double t) {
        int r = (int) Math.round((a >> 16) * (1 - t) + (b >> 16) * t);
        int g = (int) Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int blue = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | blue;
    }
}
