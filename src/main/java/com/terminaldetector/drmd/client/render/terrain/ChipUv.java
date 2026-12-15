package com.terminaldetector.drmd.client.render.terrain;

/** A lost 4³ bit has X,Z,Y strides 1,4,16. The mesh's eight corners are
 * encoded X,Y,Z instead. Return a pair of exact quarter coordinates in [0,4]. */
final class ChipUv {
    private ChipUv() {}

    static boolean interior(int bit,int side){
        int layer=side<2 ? bit>>>4 : side<4 ? (bit>>>2)&3 : bit&3;
        return layer!=((side&1)==0 ? 0 : 3);
    }

    static int grid(int bit,int side,int corner){
        int x=(bit&3)+(corner&1);
        int y=(bit>>>4)+((corner>>>1)&1);
        int z=((bit>>>2)&3)+((corner>>>2)&1);
        int u=switch(side){case 2 -> 4-x;case 4 -> z;case 5 -> 4-z;default -> x;};
        int v=switch(side){case 0 -> 4-z;case 1 -> z;default -> 4-y;};
        return u | (v<<3);
    }

    /** Interpolate a rotated or mirrored baked quad in the block's own tangent plane.
     * Reject partial model quads so they cannot address an unrelated atlas entry. */
    static boolean baked(int[] data,int side,int grid,float[] out,int offset){
        int stride=data.length/4;
        if(stride<6)return false;
        int a=side<4?0:2,b=side<2?2:1;
        float u=(grid&7)*.25f,v=(grid>>>3)*.25f;
        if(side==2||side==5)u=1-u;
        if(side!=1)v=1-v;
        float s=0,t=0;
        int mask=0;
        for(int n=0;n<4;n++){
            int p=n*stride;
            float x=Float.intBitsToFloat(data[p+a]),y=Float.intBitsToFloat(data[p+b]);
            if((x!=0&&x!=1)||(y!=0&&y!=1))return false;
            mask|=1<<((int)x+2*(int)y);
            float weight=(x==0?1-u:u)*(y==0?1-v:v);
            s+=weight*Float.intBitsToFloat(data[p+4]);
            t+=weight*Float.intBitsToFloat(data[p+5]);
        }
        if(mask!=15 || !Float.isFinite(s) || !Float.isFinite(t))return false;
        out[offset]=s;
        out[offset+1]=t;
        return true;
    }
}
