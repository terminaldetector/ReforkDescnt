package com.terminaldetector.drmd.client.sky;

import java.util.Arrays;

/** Native ownership is per 16³ section, including vertically stacked dish parts.
 * Each float holds at most 19 exact bits. Rows correspond to the shader's Z-major Y planes. */
final class CubismStationCoverage {
    static final int NX=19, NY=10, NZ=9;
    @FunctionalInterface interface Ready { boolean test(int x,int y,int z); }
    final float[] rows=new float[NY*NZ];
    final int x0,y0,z0;
    CubismStationCoverage(int x,int y,int z){
        x0=(x+CubismStationVoxels.X)>>4;
        y0=(y+CubismStationVoxels.Y)>>4;
        z0=(z+CubismStationVoxels.Z)>>4;
    }
    void sample(int eyeX,int eyeY,int eyeZ,int radius,Ready ready){
        Arrays.fill(rows,0);
        // BuiltChunkStorage wraps outside the current view. Never test an aliased slot.
        int west=Math.max(0,eyeX-radius-x0),east=Math.min(NX-1,eyeX+radius-x0);
        if(west>east)return;
        for(int y=Math.max(0,eyeY-radius-y0);y<=Math.min(NY-1,eyeY+radius-y0);y++)
            for(int z=Math.max(0,eyeZ-radius-z0);z<=Math.min(NZ-1,eyeZ+radius-z0);z++){
                int bits=0;
                for(int x=west;x<=east;x++)
                    if(ready.test(x0+x,y0+y,z0+z))bits|=1<<x;
                rows[y*NZ+z]=bits;
            }
    }
}
