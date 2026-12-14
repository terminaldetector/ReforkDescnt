package com.terminaldetector.drmd.entity.model;

import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Vector3f;

import java.util.ArrayList;

/** Faceted copper bell, skirt, instrument band and ventral keel, baked once per chassis.
 * UV rectangles sample painted solid islands on the original 128px tripod atlas. */
final class TripodMantle {
    private record Ring(float y, float rx, float rz, float sweep) {
        Vector3f point(double a) {
            double x = Math.sin(a), z = Math.cos(a);
            return new Vector3f((float)(x*rx), y, (float)(z*rz + x*x*sweep)).mul(1/16f);
        }
    }
    private record Panel(Vector3f a, Vector3f b, Vector3f c, Vector3f d, Vector3f normal,
                         int u, int v, boolean luminous) {
        void draw(MatrixStack.Entry entry, VertexConsumer out, int light, int overlay, int color) {
            vertex(entry,out,light,overlay,color,a,u,v);
            vertex(entry,out,light,overlay,color,b,u+5,v);
            vertex(entry,out,light,overlay,color,c,u+5,v+3);
            vertex(entry,out,light,overlay,color,d,u,v+3);
        }
        private void vertex(MatrixStack.Entry entry, VertexConsumer out, int light, int overlay, int color,
                            Vector3f p, int x, int y) {
            out.vertex(entry,p.x,p.y,p.z).color(color).texture((x+.5f)/128,(y+.5f)/128)
                .overlay(overlay).light(light).normal(entry,normal.x,normal.y,normal.z);
        }
    }

    private final Panel[] panels;
    TripodMantle(int type, int sides) {
        float width = 17 + 1.75f*type, depth = 12 + type;
        float sweep = switch(type) {case 0 -> 6; case 1 -> 2; case 2 -> -2; default -> 1;};
        Ring[] rings = {
            new Ring(-15, 3, 3, 0), new Ring(-12, 10, 8, 0),
            new Ring(-7, width-2, depth-1, sweep), new Ring(-5, width, depth, sweep),
            new Ring(-3, width, depth, sweep), new Ring(1, width-2, depth, sweep),
            new Ring(6, 13, 11, 0), new Ring(10, 8, 8, 0)
        };
        var quads=new ArrayList<Panel>();
        for (int j=0;j<rings.length-1;j++) for (int i=0;i<sides;i++) {
            double start=(i-.5)*Math.PI*2/sides, end=(i+.5)*Math.PI*2/sides;
            var a=rings[j].point(start); var b=rings[j].point(end);
            var c=rings[j+1].point(end); var d=rings[j+1].point(start);
            var n=new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a)).normalize();
            boolean lit=j==3 && i%3==0;
            int u=lit ? 82 : j==3 || j>=5 ? 30 : j==2 ? 80 : i%3==1 ? 21 : 3;
            int v=lit ? 6 : j==3 || j>=5 ? 80 : j==2 ? 4 : 23;
            quads.add(new Panel(a,b,c,d,n,u,v,lit));
        }
        panels=quads.toArray(Panel[]::new);
    }
    void render(MatrixStack matrices, VertexConsumer out, int light, int overlay, int color) {
        render(matrices,out,light,overlay,color,false,0,0,0);
    }
    void render(MatrixStack matrices, VertexConsumer out,int light,int overlay,int color,
                boolean powered,float port,float starboard,float optics) {
        var entry=matrices.peek();
        for(Panel p:panels){
            float wear=p.a.x+p.b.x<0?port:starboard;
            if(p.luminous&&p.a.z+p.b.z<-.12f)wear=Math.max(wear,optics);
            boolean lit=p.luminous&&powered&&wear<1;
            int tint=color;
            if(p.luminous&&!lit)tint=(color&0xff000000)|0x312d2b;
            else if(wear>0){
                int red=(int)(((color>>16)&255)*(1-.24f*wear));
                int green=(int)(((color>>8)&255)*(1-.64f*wear));
                int blue=(int)((color&255)*(1-.79f*wear));
                tint=(color&0xff000000)|(red<<16)|(green<<8)|blue;
            }
            p.draw(entry,out,lit?0xf000f0:light,overlay,tint);
        }
    }
}
