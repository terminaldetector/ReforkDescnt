package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.TechCity;
import java.util.Arrays;

/** One exactly representable 19-bit float per X row, indexed by Y then Z.
 * Only sections containing proxy faces are candidates for a readiness query. */
final class MeridianCoverage {
    static final int X=(TechCity.CENTER_X-TechCity.RADIUS)>>4;
    static final int Y=(TechCity.DECK_Y-35)>>4;
    static final int Z=(TechCity.CENTER_Z-TechCity.RADIUS)>>4;
    static final int N=((TechCity.CENTER_X+TechCity.RADIUS)>>4)-X+1;
    static final int H=((TechCity.DECK_Y+TechCity.HEIGHT)>>4)-Y+1;
    private final int[] used=new int[N*H];
    final float[] rows=new float[N*H];

    void include(int x0,int y0,int z0,int x1,int y1,int z1){
        int l=((TechCity.CENTER_X+x0)>>4)-X;
        int r=((TechCity.CENTER_X+x1)>>4)-X;
        int mask=((2<<r)-1)&(-1<<l);
        for(int y=(TechCity.DECK_Y+y0)>>4;y<=(TechCity.DECK_Y+y1)>>4;y++)
            for(int z=(TechCity.CENTER_Z+z0)>>4;z<=(TechCity.CENTER_Z+z1)>>4;z++)
                used[(y-Y)*N+z-Z]|=mask;
    }

    /** Returns true only if there is no remaining proxy face to draw. */
    boolean sample(int x,int y,int z,int radius,CubismStationCoverage.Ready ready){
        Arrays.fill(rows,0);
        int l=Math.max(0,x-radius-X), r=Math.min(N-1,x+radius-X);
        if(l>r)return false;
        int mask=((2<<r)-1)&(-1<<l);
        boolean complete=true;
        for(int i=0;i<used.length;i++){
            int bits=used[i];
            if(bits==0)continue;
            int sy=Y+i/N, sz=Z+i%N;
            if(Math.abs(sy-y)>radius || Math.abs(sz-z)>radius){complete=false;continue;}
            int found=0;
            for(int probe=bits&mask;probe!=0;probe&=probe-1){
                int dx=Integer.numberOfTrailingZeros(probe);
                if(ready.test(X+dx,sy,sz))found|=1<<dx;
            }
            rows[i]=found;
            if(found!=bits)complete=false;
        }
        return complete;
    }
}
