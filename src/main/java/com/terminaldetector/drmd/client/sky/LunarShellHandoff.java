package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.ArchonMoon;
import net.minecraft.util.math.Vec3d;

/** Measured section coverage around the closest point of the Archon shell. All coordinates are world aligned. */
final class LunarShellHandoff {
    static final int WIDTH = 7;
    // The generator interpolates its density lattice. Cover one extra cell at either end of the relief.
    private static final int MARGIN = 8;
    private static final int RADIUS = ArchonMoon.RADIUS;

    private LunarShellHandoff() {}

    // Select the best conditioned orthographic chart. Its normal component is at least 1/sqrt(3).
    static Window near(Vec3d eye, double range) {
        double x = eye.x - ArchonMoon.CENTER_X, y = eye.y - ArchonMoon.CENTER_Y, z = eye.z - ArchonMoon.CENTER_Z;
        double distance = Math.sqrt(x * x + y * y + z * z);
        if (distance < RADIUS || distance - RADIUS >= range) return null;
        double scale = RADIUS / distance;
        if (Math.abs(x) >= Math.abs(y) && Math.abs(x) >= Math.abs(z))
            return window(0, x, ArchonMoon.CENTER_Y + y * scale, ArchonMoon.CENTER_Z + z * scale);
        if (Math.abs(y) >= Math.abs(z))
            return window(1, y, ArchonMoon.CENTER_X + x * scale, ArchonMoon.CENTER_Z + z * scale);
        return window(2, z, ArchonMoon.CENTER_X + x * scale, ArchonMoon.CENTER_Y + y * scale);
    }

    private static Window window(int axis, double normal, double u, double v) {
        return new Window(axis, normal < 0 ? -1 : 1, section(u) - WIDTH / 2, section(v) - WIDTH / 2);
    }

    record Window(int axis, int sign, int firstU, int firstV) {
        int[] sample(CubeReadiness readiness) {
            int[] rows = new int[WIDTH];
            int uCenter = axis == 0 ? ArchonMoon.CENTER_Y : ArchonMoon.CENTER_X;
            int vCenter = axis == 2 ? ArchonMoon.CENTER_Y : ArchonMoon.CENTER_Z;
            int normalCenter = switch (axis) {
                case 0 -> ArchonMoon.CENTER_X;
                case 1 -> ArchonMoon.CENTER_Y;
                default -> ArchonMoon.CENTER_Z;
            };
            for (int v = 0; v < WIDTH; v++) {
                int v0 = (firstV + v) * 16 - vCenter;
                for (int u = 0; u < WIDTH; u++) {
                    int u0 = (firstU + u) * 16 - uCenter;
                    // The closest/farthest corners bound the entire physical surface band in this 16x16 tile.
                    double far = radialNormal(RADIUS + MARGIN, nearest(u0), nearest(v0));
                    int maxU = farthest(u0), maxV = farthest(v0);
                    double relief = ArchonMoon.MAX_RELIEF;
                    if (axis == 1) {
                        // This chart uses world X/Z. Include the interpolation halo around the entire tile.
                        double dx = maxU + MARGIN, dz = maxV + MARGIN;
                        relief = ArchonMoon.reliefLimit(dx * dx + dz * dz);
                    }
                    double near = radialNormal(RADIUS - relief - MARGIN, maxU, maxV);
                    int first = section(normalCenter + (sign < 0 ? -far : near));
                    int last = section(normalCenter + (sign < 0 ? -near : far));
                    if (columnReady(firstU + u, firstV + v, first, last, readiness)) rows[v] |= 1 << u;
                }
            }
            return rows;
        }

        private boolean columnReady(int u, int v, int first, int last, CubeReadiness readiness) {
            for (int n = first; n <= last; n++) {
                int x = axis == 0 ? n : u;
                int y = axis == 0 ? u : axis == 1 ? n : v;
                int z = axis == 2 ? n : v;
                if (!readiness.ready(x, y, z)) return false;
            }
            return true;
        }

        double eyeU(Vec3d eye) { return axis == 0 ? eye.y : eye.x; }
        double eyeV(Vec3d eye) { return axis == 2 ? eye.y : eye.z; }
    }

    private static double radialNormal(double radius, int u, int v) {
        return Math.sqrt(radius * radius - (double) u * u - (double) v * v);
    }

    private static int nearest(int min) { return Math.max(0, Math.max(min, -min - 16)); }
    private static int farthest(int min) { return Math.max(Math.abs(min), Math.abs(min + 16)); }
    private static int section(double p) { return (int) Math.floor(p / 16); }

    interface CubeReadiness {
        boolean ready(int x, int y, int z);
    }
}
