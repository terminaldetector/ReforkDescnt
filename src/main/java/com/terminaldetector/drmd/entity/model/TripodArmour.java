package com.terminaldetector.drmd.entity.model;

import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Vector3f;

import java.util.ArrayList;

/** Tapered split fairings and external actuator rings. Baked once, bound to
 * the same telescoping shafts as the actual ankle and knee. */
final class TripodArmour {
    private static final TripodArmour[] LINKS=new TripodArmour[10];
    static {
        for(int i=0;i<5;i++){
            LINKS[i*2]=new TripodArmour(i,false);
            LINKS[i*2+1]=new TripodArmour(i,true);
        }
    }

    private record Plate(Vector3f a,Vector3f b,Vector3f c,Vector3f d,Vector3f normal,int u,int v,float breaksAt) {
        void paint(MatrixStack.Entry frame,VertexConsumer out,int light,int overlay,int tint){
            vertex(frame,out,light,overlay,tint,a,u,v);
            vertex(frame,out,light,overlay,tint,b,u+4,v);
            vertex(frame,out,light,overlay,tint,c,u+4,v+5);
            vertex(frame,out,light,overlay,tint,d,u,v+5);
        }
        private static void vertex(MatrixStack.Entry frame,VertexConsumer out,int light,int overlay,
                                   int tint,Vector3f p,int u,int v,Vector3f normal){
            out.vertex(frame,p.x,p.y,p.z).color(tint).texture((u+.5f)/128,(v+.5f)/128)
                .overlay(overlay).light(light).normal(frame,normal.x,normal.y,normal.z);
        }
        private void vertex(MatrixStack.Entry frame,VertexConsumer out,int light,int overlay,int tint,Vector3f p,int u,int v){
            vertex(frame,out,light,overlay,tint,p,u,v,normal);
        }
    }
    private final Plate[] plates;
    private TripodArmour(int variant,boolean lower){
        var all=new ArrayList<Plate>();
        float r=(lower?2.25f:2.94f)+switch(variant){case 1->.4f;case 2->.72f;case 3->.88f;case 4->.15f;default->0f;};
        float extent=lower?33:26;
        int facets=variant==3?10:8;
        for(int i=0;i<facets;i++){
            double a=(i-.5)*2*Math.PI/facets,b=(i+.5)*2*Math.PI/facets;
            // Hydraulic collars stay attached after a replaceable plate breaks off.
            section(all,a,b,r*1.08f,r*1.08f,1.2f,3.2f,70,32,2);
            section(all,a,b,r*.81f,r*.82f,extent-5,extent-3,32,75,2);
            if(i==facets/2||variant==0&&i%3==1)continue;
            float end=extent*(variant==0?.47f:variant==4?.52f:variant==1?.62f:.74f);
            section(all,a,b,r,r*.87f,3.2f,end,i%2==0?4:22,22,.42f+.12f*(i%5));
            section(all,a,b,r*.87f,r*.64f,end,end+1.2f,69,31,.42f+.12f*(i%5));
        }
        plates=all.toArray(Plate[]::new);
    }
    private static Vector3f point(double a,float radius,float y){
        return new Vector3f((float)Math.sin(a)*radius,y,(float)Math.cos(a)*radius).mul(1/16f);
    }
    private static void section(ArrayList<Plate> all,double start,double end,float r1,float r2,
                                float y1,float y2,int u,int v,float limit){
        var a=point(start,r1,y1);var b=point(end,r1,y1);
        var c=point(end,r2,y2);var d=point(start,r2,y2);
        var normal=new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a)).normalize();
        all.add(new Plate(a,b,c,d,normal,u,v,limit));
    }
    static void draw(int variant,boolean lower,float damage,MatrixStack matrices,VertexConsumer out,int light,int overlay,int tint){
        var frame=matrices.peek();
        for(var p:LINKS[variant*2+(lower?1:0)].plates)if(damage<p.breaksAt)p.paint(frame,out,light,overlay,tint);
    }
}
