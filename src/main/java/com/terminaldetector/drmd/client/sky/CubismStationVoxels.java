package com.terminaldetector.drmd.client.sky;

import java.util.Arrays;

/**
 * The station generator has a fixed 281 × 133 × 129 envelope. Extract its exterior
 * once, merging coplanar runs of a material. No level, chunks or renderer on this worker.
 * The scratch grid costs 4.6 MiB and is dropped before the result reaches the render thread.
 */
final class CubismStationVoxels {
    static final int X = -140, Y = -42, Z = -64;
    private static final int[] MIN = {X,Y,Z};
    private static final int[] SIZE = {281,133,129};
    private static final int[] STRIDE = {1,SIZE[0],SIZE[0]*SIZE[1]};
    @FunctionalInterface interface Sample { byte material(int x,int y,int z); }

    // Two words per rectangle. Coordinates are offset from the smallest voxel corner.
    private int[] faces = new int[8192];
    private int used;

    static CubismStationVoxels build(Sample source) {
        var result = new CubismStationVoxels();
        byte[] grid = new byte[STRIDE[2]*SIZE[2]];
        int index=0;
        for(int z=Z;z<Z+SIZE[2];z++)for(int y=Y;y<Y+SIZE[1];y++)for(int x=X;x<X+SIZE[0];x++)
            grid[index++]=source.material(x,y,z);
        byte[] mask=new byte[SIZE[0]*SIZE[1]];
        for(int axis=0;axis<3;axis++){
            int u=(axis+1)%3, v=(axis+2)%3;
            for(int d=0;d<SIZE[axis];d++)for(int sign=-1;sign<=1;sign+=2) {
                boolean boundary=d+sign<0||d+sign>=SIZE[axis];
                int at=0;
                for(int j=0;j<SIZE[v];j++){
                    int n=d*STRIDE[axis]+j*STRIDE[v];
                    for(int i=0;i<SIZE[u];i++,n+=STRIDE[u]){
                        byte value=grid[n];
                        mask[at++]=value!=0 && (boundary || grid[n+sign*STRIDE[axis]]==0) ? value : 0;
                    }
                }
                result.merge(mask,axis,d,sign,SIZE[u],SIZE[v]);
            }
        }
        return result;
    }

    private void merge(byte[] mask,int axis,int d,int sign,int width,int height) {
        for(int j=0;j<height;j++)for(int i=0;i<width;){
            int a=j*width+i;
            byte value=mask[a];
            if(value==0){i++;continue;}
            int w=1,h=1;
            while(i+w<width && mask[a+w]==value)w++;
            rows:while(j+h<height){
                for(int k=0;k<w;k++)if(mask[a+h*width+k]!=value)break rows;
                h++;
            }
            for(int k=0;k<h;k++)Arrays.fill(mask,a+k*width,a+k*width+w,(byte)0);
            if(used==faces.length)faces=Arrays.copyOf(faces,faces.length*2);
            // Each coordinate/extent fits nine bits, material IDs use eight.
            faces[used++]=d|(i<<9)|(j<<18)|(axis<<27)|(sign>0?1<<29:0);
            faces[used++]=w|(h<<9)|((value&255)<<18);
            i+=w;
        }
    }

    int quads(){return used/2;}

    void emit(CubismStationMesh.Sink sink,int[] palette){
        float[] p=new float[3];
        for(int i=0;i<used;i+=2){
            int a=faces[i],b=faces[i+1],axis=(a>>27)&3;
            int u=(axis+1)%3,v=(axis+2)%3;
            boolean positive=(a&(1<<29))!=0;
            int color=palette[b>>>18];
            p[axis]=MIN[axis]+(a&511)+(positive?.5f:-.5f);
            p[u]=MIN[u]+((a>>9)&511)-.5f;
            p[v]=MIN[v]+((a>>18)&511)-.5f;
            int w=b&511,h=(b>>9)&511;
            sink.vertex(p[0],p[1],p[2],color);
            if(positive)p[u]+=w;else p[v]+=h;
            sink.vertex(p[0],p[1],p[2],color);
            if(positive)p[v]+=h;else p[u]+=w;
            sink.vertex(p[0],p[1],p[2],color);
            if(positive)p[u]-=w;else p[v]-=h;
            sink.vertex(p[0],p[1],p[2],color);
        }
    }
}
