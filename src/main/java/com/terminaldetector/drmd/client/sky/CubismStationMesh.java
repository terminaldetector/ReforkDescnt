package com.terminaldetector.drmd.client.sky;

import java.util.function.DoubleUnaryOperator;

/** Local, unscaled LOD of the coastal station. Quads are emitted once into a static VBO. */
public final class CubismStationMesh {
    @FunctionalInterface public interface Sink { void vertex(float x,float y,float z,int argb); }
    public record Dish(double x,double y,double z,double nx,double ny,double nz) {}
    private record V(double x,double y,double z) {
        V add(V v){return new V(x+v.x,y+v.y,z+v.z);}
        V sub(V v){return new V(x-v.x,y-v.y,z-v.z);}
        V scale(double k){return new V(x*k,y*k,z*k);}
        V unit(){return scale(1/Math.sqrt(x*x+y*y+z*z));}
        V cross(V v){return new V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
    }
    private static final V UP = new V(0,1,0);
    private static final int STEEL = 0xff435363, PIER = 0xff7b8992, SHADOW = 0xff26394d;
    private static final int LIGHT = 0x015af6ff, BEACON = 0x01ff6622;
    private static final int SEGMENTS = 48;
    private final Sink sink;
    private CubismStationMesh(Sink sink) { this.sink=sink; }

    public static void emit(Sink sink, Dish[] dishes, double radius, double focalLength, DoubleUnaryOperator sag) {
        var mesh=new CubismStationMesh(sink);
        mesh.box(0,-3,-2,140,3.5,42,PIER);
        mesh.box(0,16,24,26,16,12,STEEL);
        mesh.box(0,25,24,26.5,2,12.5,LIGHT);
        mesh.box(0,32,24,27,1,13,PIER);
        for(var d:dishes) mesh.mount(d);
        for(var d:dishes) mesh.reflector(d,radius,focalLength,sag);
    }

    private void mount(Dish d) {
        box(d.x,5,d.z,16,5,16,STEEL);
        box(d.x,10,d.z,17,.8,17,PIER);
        box(d.x,12,d.z,12,1.5,12,SHADOW);
        for(int side=-1;side<=1;side+=2) {
            box(d.x+9*side,(d.y+12)/2,d.z,2.5,(d.y-12)/2,3,PIER);
            rod(new V(d.x+9*side,13,d.z-9),new V(d.x+9*side,d.y-6,d.z),1.4,STEEL);
        }
        box(d.x,d.y-2,d.z,13,3,3,SHADOW);
    }

    private void reflector(Dish d, double radius, double focalLength, DoubleUnaryOperator sag) {
        V root=new V(d.x,d.y,d.z), n=new V(d.nx,d.ny,d.nz).unit();
        V u=UP.cross(n).unit(), v=n.cross(u);
        V focus=root.add(n.scale(focalLength));
        for (int i=0;i<SEGMENTS;i++) {
            double a=i*2*Math.PI/SEGMENTS, b=(i+1)*2*Math.PI/SEGMENTS;
            V left=u.scale(Math.cos(a)).add(v.scale(Math.sin(a)));
            V right=u.scale(Math.cos(b)).add(v.scale(Math.sin(b)));
            V p=root,q=root;
            for(int step=1;step<=8;step++) {
                double r=radius*step/8;
                V center=root.add(n.scale(sag.applyAsDouble(r)));
                V nextP=center.add(left.scale(r)), nextQ=center.add(right.scale(r));
                int panel=((i/2+step)&1)==0 ? 0xffe4edf1 : 0xffc7d7e0;
                quad(p,nextP,nextQ,q,panel);
                if(i%4==0) rod(p.sub(n),nextP.sub(n),.45,STEEL);
                p=nextP; q=nextQ;
            }
            quad(p,q,q.sub(n.scale(2)),p.sub(n.scale(2)),STEEL);
            if(i%12==0) {
                rod(root.add(n.scale(sag.applyAsDouble(28))).add(left.scale(28)),focus,.48,SHADOW);
                box(p.x,p.y,p.z,1.25,1.25,1.25,BEACON);
            }
        }
        box(focus.x,focus.y,focus.z,2.2,2.2,2.2,LIGHT);
    }

    private void rod(V from,V to,double thickness,int color) {
        V axis=to.sub(from).unit();
        V p=axis.cross(Math.abs(axis.y)>.95 ? new V(1,0,0):UP).unit().scale(thickness);
        V q=axis.cross(p);
        quad(from.add(p),to.add(p),to.sub(p),from.sub(p),color);
        quad(from.add(q),to.add(q),to.sub(q),from.sub(q),color);
    }

    private void box(double x,double y,double z,double w,double h,double d,int color) {
        double x0=x-w,x1=x+w,y0=y-h,y1=y+h,z0=z-d,z1=z+d;
        for(int side=0;side<2;side++) {
            double a=side==0?x0:x1,c=side==0?z0:z1,b=side==0?y0:y1;
            quad(new V(a,y0,z0),new V(a,y0,z1),new V(a,y1,z1),new V(a,y1,z0),color);
            quad(new V(x0,y0,c),new V(x1,y0,c),new V(x1,y1,c),new V(x0,y1,c),color);
            quad(new V(x0,b,z0),new V(x1,b,z0),new V(x1,b,z1),new V(x0,b,z1),color);
        }
    }
    private void quad(V a,V b,V c,V d,int color) {
        vertex(a,color); vertex(b,color); vertex(c,color); vertex(d,color);
    }
    private void vertex(V v,int color){sink.vertex((float)v.x,(float)v.y,(float)v.z,color);}
}
