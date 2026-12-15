package com.terminaldetector.drmd.world.geometry;

import static com.terminaldetector.drmd.world.geometry.HybridMesh.Point;

/**
 * Eight shared depth samples per block. Use integer XYZ including the full
 * cubic Y range. A two-block lattice smooths the field before quantization.
 * No world positions or mutable generator state enter the geometry caches.
 */
final class GroundRelief {
    private GroundRelief() {}

    private static int knot(int x, int y, int z) {
        int h = x * 0x8da6b343 ^ y * 0xd8163841 ^ z * 0xcb1ab31f;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        h = (h ^ (h >>> 15)) * 0x846ca68b;
        return h >>> 30;
    }

    static int sites(int x, int y, int z) {
        int knots = 0;
        for (int i = 0; i < 8; i++)
            knots |= knot((x >> 1) + (i & 1), (y >> 1) + (i >> 2),
                    (z >> 1) + (i >> 1 & 1)) << (2 * i);
        int result = 0;
        for (int i = 0; i < 8; i++) {
            // Odd sites average the knots on both sides of each odd axis.
            int odd = i ^ ((x & 1) | (z & 1) << 1 | (y & 1) << 2);
            int start = i & ~odd;
            int sum = 0;
            for (int sub = odd; ; sub = (sub - 1) & odd) {
                sum += (knots >>> (2 * (start | sub))) & 3;
                if (sub == 0) break;
            }
            int count = 1 << Integer.bitCount(odd);
            result |= ((sum + count / 2) / count) << (2 * i);
        }
        return result;
    }

    // A zero derivative at each end keeps both the displacement and the
    // tangent continuous on the face shared by independently baked sections.
    private static double curve(double x) { return x * x * (3 - 2*x); }
    private static double slope(double x) { return 6*x*(1-x); }

    static Point offset(Point[] controls, Point g) {
        return HybridMesh.interpolate(controls, curve(g.x()), curve(g.y()), curve(g.z()));
    }

    /** Transform the original normal by the cofactor of the deformation Jacobian. */
    static Point normal(Point[] controls, Point g, Point n) {
        double u = curve(g.x()), v = curve(g.y()), w = curve(g.z());
        double xx=1, xy=0, xz=0, yx=0, yy=1, yz=0, zx=0, zy=0, zz=1;
        for (int i=0; i<8; i++) {
            Point p=controls[i];
            boolean right=(i&1)!=0, top=(i&4)!=0, front=(i&2)!=0;
            double a=right?u:1-u, b=top?v:1-v, c=front?w:1-w;
            double dx=(right?1:-1)*slope(g.x())*b*c;
            double dy=(top?1:-1)*slope(g.y())*a*c;
            double dz=(front?1:-1)*slope(g.z())*a*b;
            xx+=p.x()*dx; xy+=p.x()*dy; xz+=p.x()*dz;
            yx+=p.y()*dx; yy+=p.y()*dy; yz+=p.y()*dz;
            zx+=p.z()*dx; zy+=p.z()*dy; zz+=p.z()*dz;
        }
        return new Point((yy*zz-yz*zy)*n.x()+(yz*zx-yx*zz)*n.y()+(yx*zy-yy*zx)*n.z(),
                (xz*zy-xy*zz)*n.x()+(xx*zz-xz*zx)*n.y()+(xy*zx-xx*zy)*n.z(),
                (xy*yz-xz*yy)*n.x()+(xz*yx-xx*yz)*n.y()+(xx*yy-xy*yx)*n.z());
    }
}
