package com.terminaldetector.drmd.client.light;

import net.minecraft.util.math.Vec3d;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

/** One reusable, camera-relative batch. The shader uses the same array size. */
public final class LightCollector {
    static final int LIMIT=24;
    final float[] start=new float[4*LIMIT], end=new float[4*LIMIT], tint=new float[4*LIMIT];
    private final double[] scores=new double[LIMIT];
    private final FrustumIntersection visible=new FrustumIntersection();
    private Vec3d eye;
    int size;
    private boolean dynamic;

    void begin(Vec3d camera,Matrix4f vp) {
        eye=camera;
        visible.set(vp);
        size=0;
        dynamic=true;
    }

    void blocks() {dynamic=false;}

    public void point(Vec3d position,int rgb,float radius,float power) {
        segment(position,position,rgb,radius,power);
    }

    public void segment(Vec3d a,Vec3d b,int rgb,float radius,float power) {
        if (!(radius>0 && radius<=32 && power>0 && power<=8) || (rgb&0xffffff)==0) return;
        double x=a.x-eye.x,y=a.y-eye.y,z=a.z-eye.z;
        double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
        double length2=dx*dx+dy*dy+dz*dz;
        double t=length2>1e-10 ? Math.clamp(-(x*dx+y*dy+z*dz)/length2,0,1) : 0;
        double u=x+t*dx,v=y+t*dy,w=z+t*dz;
        double d2=u*u+v*v+w*w;
        if (!Double.isFinite(length2) || !(d2<(80+radius)*(80+radius))) return;
        if (!visible.testAab((float)(x+Math.min(0,dx))-radius,(float)(y+Math.min(0,dy))-radius,
                (float)(z+Math.min(0,dz))-radius,(float)(x+Math.max(0,dx))+radius,
                (float)(y+Math.max(0,dy))+radius,(float)(z+Math.max(0,dz))+radius)) return;
        // Rank by apparent coverage. Fast transients should still be visible among lamps.
        double score=(dynamic?3:1)*power*radius*radius/(radius*radius+d2);
        int slot=size;
        if (size==LIMIT) {
            slot=0;
            for(int i=1;i<size;i++) if(scores[i]<scores[slot]) slot=i;
            if(score<=scores[slot])return;
        } else size++;
        scores[slot]=score;
        int k=slot*4;
        start[k]=(float)x;start[k+1]=(float)y;start[k+2]=(float)z;start[k+3]=radius;
        end[k]=(float)(x+dx);end[k+1]=(float)(y+dy);end[k+2]=(float)(z+dz);end[k+3]=power;
        tint[k]=((rgb>>>16)&255)/255f;tint[k+1]=((rgb>>>8)&255)/255f;
        tint[k+2]=(rgb&255)/255f;tint[k+3]=1;
    }
}
