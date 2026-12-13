package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.Collection;

/**
 * Three axial silhouettes of the current local voxel grid. A column contributes
 * one unit of projected area however deep it is. Opposite faces have the same
 * silhouette but expose different cells to the incoming air. Local coordinate
 * spans are at most 160 cells on a BlockBody, so a byte stores depth plus one.
 */
public final class OrbitalHull {
    private final Projection x, y, z;
    private final Vec3 centre;

    public OrbitalHull(Collection<BlockPos> cells, Vec3 centre) {
        if (cells.isEmpty()) throw new IllegalArgumentException("empty orbital hull");
        this.centre = centre;
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0;
        int x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (var p : cells) {
            x0 = Math.min(x0, p.getX()); x1 = Math.max(x1, p.getX());
            y0 = Math.min(y0, p.getY()); y1 = Math.max(y1, p.getY());
            z0 = Math.min(z0, p.getZ()); z1 = Math.max(z1, p.getZ());
        }
        x = new Projection(x0, x1, y0, y1, z0, z1);
        y = new Projection(y0, y1, z0, z1, x0, x1);
        z = new Projection(z0, z1, x0, x1, y0, y1);
        for (var p : cells) {
            x.add(p.getX(), p.getY(), p.getZ());
            y.add(p.getY(), p.getZ(), p.getX());
            z.add(p.getZ(), p.getX(), p.getY());
        }
    }

    private static final class Projection {
        final int origin, u0, v0, width, height;
        final byte[] low, high;
        int area;
        double sumU, sumV;

        Projection(int min, int max, int u0, int u1, int v0, int v1) {
            if ((long) max - min >= 255 || (long) u1 - u0 >= 255 || (long) v1 - v0 >= 255)
                throw new IllegalArgumentException("oversized orbital hull");
            this.origin = min;
            this.u0 = u0;
            this.v0 = v0;
            width = u1 - u0 + 1;
            height = v1 - v0 + 1;
            low = new byte[width * height];
            high = new byte[low.length];
        }

        void add(int depth, int u, int v) {
            int index = (v - v0) * width + (u - u0);
            int value = depth - origin + 1;
            if (low[index] == 0) {
                area++;
                sumU += u + .5;
                sumV += v + .5;
                low[index] = high[index] = (byte) value;
            } else {
                if (value < Byte.toUnsignedInt(low[index])) low[index] = (byte) value;
                if (value > Byte.toUnsignedInt(high[index])) high[index] = (byte) value;
            }
        }

        boolean exposed(int depth, int u, int v, boolean positive) {
            if (u < u0 || u - u0 >= width || v < v0 || v - v0 >= height) return false;
            int index = (v - v0) * width + (u - u0);
            int value = Byte.toUnsignedInt(positive ? high[index] : low[index]);
            return value != 0 && value == depth - origin + 1;
        }
    }

    public boolean exposed(BlockPos p, Direction leadingFace) {
        boolean positive = leadingFace.getDirection() == Direction.AxisDirection.POSITIVE;
        return switch (leadingFace.getAxis()) {
            case X -> x.exposed(p.getX(), p.getY(), p.getZ(), positive);
            case Y -> y.exposed(p.getY(), p.getZ(), p.getX(), positive);
            case Z -> z.exposed(p.getZ(), p.getX(), p.getY(), positive);
        };
    }

    /** Interpolate the three views for oblique travel. Input is normalized in body space. */
    public double area(Vec3 direction) {
        return Math.abs(direction.x()) * x.area + Math.abs(direction.y()) * y.area + Math.abs(direction.z()) * z.area;
    }

    /** Centre of projected area relative to the body's actual mass centre, in local axes. */
    Vec3 pressureOffset(Vec3 direction, double area) {
        double a = Math.abs(direction.x()), b = Math.abs(direction.y()), c = Math.abs(direction.z());
        return new Vec3(
                b * (y.sumV - y.area * centre.x()) + c * (z.sumU - z.area * centre.x()),
                c * (z.sumV - z.area * centre.y()) + a * (x.sumU - x.area * centre.y()),
                a * (x.sumV - x.area * centre.z()) + b * (y.sumU - y.area * centre.z())
        ).scaled(1 / area);
    }
}
