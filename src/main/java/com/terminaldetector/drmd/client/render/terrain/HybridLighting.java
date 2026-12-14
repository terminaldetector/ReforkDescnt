package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Face;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;

/** One chunk-worker-local stencil per visible block. Coordinates are the original lattice,
 * so two displaced surfaces sharing an edge still see exactly the same light samples. */
final class HybridLighting {
    @FunctionalInterface
    interface Sampler { int light(int x, int y, int z); }

    private final Sampler sampler;
    private final int[] samples = new int[27], corners = new int[8];

    HybridLighting(Sampler sampler) {
        this.sampler = sampler;
    }

    private int corner(int i) {
        if (corners[i] != 0) return corners[i]-1;
        int sky=0, block=0;
        for (int j=0;j<8;j++) {
            int x=(i&1)+(j&1), y=(i>>2)+(j>>2), z=((i>>1)&1)+((j>>1)&1);
            int key=y*9+z*3+x;
            if (samples[key]==0) samples[key]=1+sampler.light(x-1,y-1,z-1);
            int value=samples[key]-1;
            sky=Math.max(sky,value>>16 & 255);
            block=Math.max(block,value & 255);
        }
        int packed=sky<<16 | block;
        corners[i]=packed+1;
        return packed;
    }

    // Texture coordinates are exact multiples of 1/4 even when world vertices are
    // displaced. Store only the contributing corners so a flat face reads just four.
    private static final int[][] WEIGHTS = weights();
    private static int[][] weights() {
        int[][] weights=new int[125][];
        for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) for (int x=0;x<=4;x++) {
            int[] row=new int[8];
            int count=0;
            for (int i=0;i<8;i++) {
                int w=((i&1)==0?4-x:x)*((i&4)==0?4-y:y)*((i&2)==0?4-z:z);
                if (w!=0) row[count++]=(w<<3)|i;
            }
            weights[(y*5+z)*5+x]=java.util.Arrays.copyOf(row,count);
        }
        return weights;
    }

    int light(Point p) {
        int key=((int)(p.y()*4)*5+(int)(p.z()*4))*5+(int)(p.x()*4);
        int[] row=WEIGHTS[key];
        if (row.length==1) return corner(row[0]&7);
        // Sum of weights is 64. Each independent 16-bit lane stays below
        // 255*64+32, allowing both light channels to be rounded together.
        int sum=0x00200020;
        for (int entry:row) sum+=corner(entry&7)*(entry>>3);
        return (sum>>>6)&0x00ff00ff;
    }

    /** The block renderer splits a quad on 0–2. For an exact parallelogram both triangles
     * can share the two diagonal vertices, including fallback normals and directional shade.
     * Check the actual cross products too, since rounding a tilted patch can change the
     * smooth/flat normal decision. No tolerance here – a shallow bend still needs its seam. */
    static boolean canPackQuad(Face face) {
        var vertices = face.vertices();
        var a = vertices.get(0).position();
        var b = vertices.get(1).position();
        var c = vertices.get(2).position();
        var d = vertices.get(3).position();
        double ux = b.x()-a.x(), uy = b.y()-a.y(), uz = b.z()-a.z();
        if (ux != c.x()-d.x() || uy != c.y()-d.y() || uz != c.z()-d.z()) return false;
        double vx = c.x()-a.x(), vy = c.y()-a.y(), vz = c.z()-a.z();
        double wx = d.x()-a.x(), wy = d.y()-a.y(), wz = d.z()-a.z();
        return uy*vz-uz*vy == vy*wz-vz*wy
                && uz*vx-ux*vz == vz*wx-vx*wz
                && ux*vy-uy*vx == vx*wy-vy*wx;
    }

    /** A bent quad still produces triangles 012 and 023. A single quad is lossless
     * if 0,2 and 3 all use the same smooth attribute in both normal tests. Point 1
     * always uses 012. Preserve a split on any fold, crease or degenerate face. */
    static boolean sharesSmoothDiagonal(Face face) {
        return smooth(face, 1, 2) && smooth(face, 2, 3);
    }

    private static boolean smooth(Face face, int i, int j) {
        var v=face.vertices();
        var a=v.get(0).position();
        var b=v.get(i).position();
        var c=v.get(j).position();
        double ux=b.x()-a.x(), uy=b.y()-a.y(), uz=b.z()-a.z();
        double vx=c.x()-a.x(), vy=c.y()-a.y(), vz=c.z()-a.z();
        double x=uy*vz-uz*vy, y=uz*vx-ux*vz, z=ux*vy-uy*vx;
        double length=Math.sqrt(x*x+y*y+z*z);
        if (length < 1e-10) return false;
        for (int k=0;k<4;k++) {
            if (k==1) continue;
            var n=v.get(k).normal();
            if (n.x()*x+n.y()*y+n.z()*z <= length*.15) return false;
        }
        return true;
    }

    static void copyDiagonal(int[] first, int[] second, int vertex, int stride) {
        int to = vertex * stride;
        int from = to * 2;
        System.arraycopy(first, from, second, to, 3);
        System.arraycopy(first, from + 4, second, to + 4, 3);
    }

    /**
     * Directional attributes depend on the geometry alone. Share them among
     * blocks with identical halos while sampling lightmaps and tint per block.
     * Packed quads store 0123. A split stores 012 and 023 independently so a
     * discontinuity on the diagonal retains its two distinct normals.
     */
    static final class Facet {
        private final int[] normals;
        private final double[] factors;

        private Facet(int size) {
            normals = new int[size];
            factors = new double[size];
        }

        static Facet prepare(Face face) {
            boolean split = !canPackQuad(face) && !sharesSmoothDiagonal(face);
            var result = new Facet(split ? 6 : 4);
            if (!result.triangle(face, 0, 1, 2, split ? 3 : 4)) return null;
            if (split && !result.triangle(face, 3, 2, 3, 3)) return null;
            return result;
        }

        private boolean triangle(Face face, int start, int second, int third, int count) {
            var vertices = face.vertices();
            var a = vertices.get(0).position();
            var b = vertices.get(second).position();
            var c = vertices.get(third).position();
            double ux=b.x()-a.x(), uy=b.y()-a.y(), uz=b.z()-a.z();
            double vx=c.x()-a.x(), vy=c.y()-a.y(), vz=c.z()-a.z();
            double x=uy*vz-uz*vy, y=uz*vx-ux*vz, z=ux*vy-uy*vx;
            double length=Math.sqrt(x*x+y*y+z*z);
            if (length < 1e-10) return false;
            for (int i=0; i<count; i++) {
                var n = vertices.get(i == 0 ? 0 : second + i - 1).normal();
                boolean smooth = n.x()*x+n.y()*y+n.z()*z > length*.15;
                double nx = smooth ? n.x() : x/length;
                double ny = smooth ? n.y() : y/length;
                double nz = smooth ? n.z() : z/length;
                normals[start+i] = packNormal(nx, ny, nz);
                factors[start+i] = intensity(nx, ny, nz);
            }
            return true;
        }

        boolean split() { return normals.length == 6; }
        int normal(int i) { return normals[i]; }
        int tint(int rgb, int i) { return shade(rgb, factors[i]); }
    }

    static int packNormal(double x, double y, double z) {
        return (Math.round((float)x * 127) & 255) | ((Math.round((float)y * 127) & 255) << 8)
                | ((Math.round((float)z * 127) & 255) << 16);
    }

    /** Continuous form of Minecraft directional shading, without a face-enum discontinuity. */
    private static double intensity(double x,double y,double z) {
        return Math.min(1,.6*x*x+(y<0?.5:1)*y*y+.8*z*z);
    }

    static int shade(int rgb,double x,double y,double z) {
        return shade(rgb, intensity(x,y,z));
    }

    private static int shade(int rgb, double s) {
        return (int)Math.round((rgb>>16&255)*s)<<16 | (int)Math.round((rgb>>8&255)*s)<<8
                | (int)Math.round((rgb&255)*s);
    }
}
