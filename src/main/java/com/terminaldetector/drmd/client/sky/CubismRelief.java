package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.PlanetScale;

import java.util.Arrays;
import java.util.concurrent.CancellationException;

/**
 * A complete conforming Earth mesh for approach and low orbit. Bisect the
 * hypotenuse of each right triangle in cube coordinates, then project its
 * vertices to the generator sphere. Every edge decision is shared by both
 * neighbours, including edges on different faces. There are no skirts.
 */
final class CubismRelief {
    record Focus(double x, double y, double z, double altitude) {
        boolean covers(Focus next) {
            double dx = next.x-x, dy = next.y-y, dz = next.z-z;
            double tolerance = Math.max(192, altitude*.15);
            return dx*dx + dy*dy + dz*dz <= tolerance*tolerance;
        }
    }

    private static final int HALF = 32768;
    private static final int SIDE = 2*HALF;
    private static final int MASK = (1<<18)-1;
    private static final int MIN_DEPTH = 10; // 32 x 32 cells even on the back face
    private static final int MAX_DEPTH = 30;
    private static final int DETAIL = 14;

    private final PlanetScale scale;
    private final long salt;
    private final double eyeX, eyeY, eyeZ, heightSq;
    private final long[] keys = new long[65536];
    private final int[] first = new int[keys.length];
    private float[] positions;
    private int[] colours;
    private int count;
    final Focus focus;

    private CubismRelief(PlanetScale scale, long salt, Focus focus) {
        this.scale = scale;
        this.salt = salt;
        this.focus = focus;
        // Avoid growing and copying the vertex arrays on each low pass.
        double relative = focus.altitude/scale.earthRadius();
        int capacity = relative < .01 ? 196608 : relative < .12 ? 147456 : 98304;
        colours = new int[capacity];
        positions = new float[capacity*3];
        double unit = HALF / Math.max(Math.abs(focus.x),Math.max(Math.abs(focus.y),Math.abs(focus.z)));
        eyeX = focus.x*unit;
        eyeY = focus.y*unit;
        eyeZ = focus.z*unit;
        double elevation = focus.altitude*HALF/scale.earthRadius();
        heightSq = elevation*elevation;
    }

    int count() { return count; }
    float[] positions() { return positions; }
    int[] colours() { return colours; }

    static CubismRelief build(PlanetScale scale, long salt, Focus focus) {
        var mesh = new CubismRelief(scale,salt,focus);
        double threshold = 2.0*SIDE*SIDE*DETAIL*DETAIL;
        for (int face=0;face<6;face++) {
            long a=point(face,0,0), b=point(face,SIDE,0), c=point(face,SIDE,SIDE), d=point(face,0,SIDE);
            mesh.triangle(a,b,c,0,threshold);
            mesh.triangle(c,d,a,0,threshold);
        }
        return mesh;
    }

    private static long point(int face, int u, int v) {
        return switch (face) {
            case 0 -> pack(SIDE,u,v);
            case 1 -> pack(0,v,u);
            case 2 -> pack(v,SIDE,u);
            case 3 -> pack(u,0,v);
            case 4 -> pack(u,v,SIDE);
            default -> pack(v,u,0);
        };
    }

    // Each lane has a spare carry bit. Until the final subdivision all
    // hypotenuse endpoints have even coordinate sums, so averaging is exact.
    private static long pack(int x,int y,int z) { return ((long)x<<36) | ((long)y<<18) | z; }
    private static int x(long p) { return (int)(p>>>36)-HALF; }
    private static int y(long p) { return ((int)(p>>>18)&MASK)-HALF; }
    private static int z(long p) { return ((int)p&MASK)-HALF; }

    private boolean refine(long mid, double threshold) {
        double dx=x(mid)-eyeX, dy=y(mid)-eyeY, dz=z(mid)-eyeZ;
        return dx*dx + dy*dy + dz*dz + heightSq < threshold;
    }

    private void triangle(long a,long b,long c,int depth,double threshold) {
        if (depth < MAX_DEPTH) {
            long mid=(a+c)>>>1;
            // Split when distance to midpoint < DETAIL * edge length. Child
            // lengths shrink by sqrt(2), so a required split always entails
            // all parent splits, on either side of the edge.
            if (depth < MIN_DEPTH || refine(mid,threshold)) {
                triangle(b,mid,a,depth+1,threshold*.5);
                triangle(c,mid,b,depth+1,threshold*.5);
                return;
            }
        }
        if ((count&1023)==0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (count+3 > colours.length) {
            colours = Arrays.copyOf(colours,2*colours.length);
            positions = Arrays.copyOf(positions,2*positions.length);
        }
        emit(a);
        emit(b);
        emit(c);
    }

    private void emit(long key) {
        int index=count++;
        int slot=(int)((key*0x9e3779b97f4a7c15L)>>>48);
        int original=first[slot]-1;
        if (original>=0 && keys[slot]==key) {
            System.arraycopy(positions,original*3,positions,index*3,3);
            colours[index]=colours[original];
            return;
        }
        keys[slot]=key;
        first[slot]=index+1;
        double a=x(key), b=y(key), c=z(key);
        double inv=1/Math.sqrt(a*a+b*b+c*c);
        CubismEarthMesh.sample(scale,salt,a*inv,b*inv,c*inv,positions,colours,index);
    }
}
