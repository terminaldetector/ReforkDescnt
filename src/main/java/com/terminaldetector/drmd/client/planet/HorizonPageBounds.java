package com.terminaldetector.drmd.client.planet;

import org.joml.Matrix4f;

/** A page's immutable source-space box. Only the four side planes can reject
 * uncompressed geometry, as true distances routinely exceed the native far plane. */
record HorizonPageBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
    static HorizonPageBounds of(float[] points, int first, int count) {
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0;
        float x1 = Float.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        for (int i = first * 12; i < (first + count) * 12; i += 3) {
            x0 = Math.min(x0, points[i]); x1 = Math.max(x1, points[i]);
            y0 = Math.min(y0, points[i+1]); y1 = Math.max(y1, points[i+1]);
            z0 = Math.min(z0, points[i+2]); z1 = Math.max(z1, points[i+2]);
        }
        return new HorizonPageBounds(x0,y0,z0,x1,y1,z1);
    }

    boolean visible(Matrix4f m, float x, float y, float z, float inner, float reach) {
        double ax = Math.max(Math.abs(minX+x), Math.abs(maxX+x));
        double ay = Math.max(Math.abs(minY+y), Math.abs(maxY+y));
        double az = Math.max(Math.abs(minZ+z), Math.abs(maxZ+z));
        // Radial projection rescales every vertex by a positive factor. The
        // smallest occurs at the furthest corner. Bound the translation too,
        // including head bob and modded view offsets, before discarding a page.
        double minScale = HorizonProjection.factor(ax,ay,az,inner,reach);
        if (!(minScale > 0)) return true;
        double pad = .02 + (ax + ay + az) * .000005;
        for (int side = 0; side < 4; side++) {
            int axis = side / 2;
            int s = (side & 1) == 0 ? 1 : -1;
            double a = m.m03() + s * m.get(0, axis);
            double b = m.m13() + s * m.get(1, axis);
            double c = m.m23() + s * m.get(2, axis);
            double d = m.m33() + s * m.get(3, axis);
            double upper = a * ((a > 0 ? maxX : minX) + x)
                         + b * ((b > 0 ? maxY : minY) + y)
                         + c * ((c > 0 ? maxZ : minZ) + z)
                         + Math.max(0, d) / minScale;
            if (upper < -pad * (1 + Math.abs(a) + Math.abs(b) + Math.abs(c))) return false;
        }
        return true;
    }
}
