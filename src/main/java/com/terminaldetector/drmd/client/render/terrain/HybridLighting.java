package com.terminaldetector.drmd.client.render.terrain;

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

    int light(Point p) {
        double sky=0,block=0;
        for (int i=0;i<8;i++) {
            double w=((i&1)==0?1-p.x():p.x())*((i&4)==0?1-p.y():p.y())*((i&2)==0?1-p.z():p.z());
            if (w==0) continue;
            int value=corner(i);
            sky+=w*(value>>16);
            block+=w*(value&255);
        }
        return (int)Math.round(sky)<<16 | (int)Math.round(block);
    }

    /** Continuous form of Minecraft directional shading, without a face-enum discontinuity. */
    static int shade(int rgb,double x,double y,double z) {
        double s=Math.min(1,.6*x*x+(y<0?.5:1)*y*y+.8*z*z);
        return (int)Math.round((rgb>>16&255)*s)<<16 | (int)Math.round((rgb>>8&255)*s)<<8
                | (int)Math.round((rgb&255)*s);
    }
}
