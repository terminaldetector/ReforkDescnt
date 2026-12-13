package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.hyrender.core.RigidMaterial;

/** Project an engineered 4³ occupancy onto a face in world-axis order, without mirroring. */
final class MasonryContact {
    private MasonryContact() {}

    // MicroGrid index is 16*y + 4*z + x. Removing the normal leaves (z,y), (x,z) or (x,y).
    static int face(long mask, int dx, int dy, int dz) {
        if (dx != 0) return (int) Long.compress(mask, dx < 0 ? 0x1111111111111111L : 0x8888888888888888L);
        if (dy != 0) return (int) (mask >>> (dy < 0 ? 0 : 48)) & 0xffff;
        return (int) Long.compress(mask, dz < 0 ? 0x000f000f000f000fL : 0xf000f000f000f000L);
    }

    static boolean bonded(long a, long b, int dx, int dy, int dz, boolean sameMaterial) {
        return bonded(a, b, dx, dy, dz, RigidMaterial.MASONRY, sameMaterial);
    }

    static boolean bonded(long a, long b, int dx, int dy, int dz, RigidMaterial material, boolean sameMaterial) {
        int patches = face(a, dx, dy, dz) & face(b, -dx, -dy, -dz);
        return holds(Integer.bitCount(patches) / 16.0, 1, material, sameMaterial);
    }

    /** Overlap with a non-grid-aligned slab, post or stair rectangle, in square blocks. */
    static double clipped(int face, double u0, double v0, double u1, double v1) {
        double area = 0;
        for (int bits = face; bits != 0; bits &= bits - 1) {
            int index = Integer.numberOfTrailingZeros(bits);
            double u = (index & 3) * .25, v = (index >> 2) * .25;
            area += Math.max(0, Math.min(u1, u+.25) - Math.max(u0, u))
                    * Math.max(0, Math.min(v1, v+.25) - Math.max(v0, v));
        }
        return area;
    }

    /** Local bond model. A continuous masonry seam retains cohesion at two of sixteen
     * patches. A mixed joint needs a quarter of its designed contact area. A narrow
     * post is measured against its own footprint, never against an entire block. */
    static boolean holds(double remaining, double footprint, boolean sameMaterial) {
        return holds(remaining, footprint, RigidMaterial.MASONRY, sameMaterial);
    }

    static boolean holds(double remaining, double footprint, RigidMaterial material, boolean sameMaterial) {
        return remaining > 0 && footprint > 0 && remaining >= footprint * material.minimumContact(sameMaterial);
    }
}
