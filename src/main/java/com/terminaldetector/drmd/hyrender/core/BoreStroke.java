package com.terminaldetector.drmd.hyrender.core;

import com.terminaldetector.drmd.world.micro.MicroGrid;

/** One finite cold-tool contact. Loss of contact never projects a line through a distant wall. */
public final class BoreStroke {
    private static final double HALF_DIAGONAL = Math.sqrt(3) / 2;

    public record Point(double x, double y, double z) {
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z))) > 31_000_000)
                throw new IllegalArgumentException("Outside the supported world");
        }
        private Point minus(Point p) { return new Point(x-p.x,y-p.y,z-p.z); }
        private double dot(Point p) { return x*p.x + y*p.y + z*p.z; }
        private double distance2(Point p) { return square(x-p.x) + square(y-p.y) + square(z-p.z); }
    }

    private record Segment(Point start, Point delta, double inverseLength2) {
        static Segment of(Point a,Point b) {
            Point d = b.minus(a);
            return new Segment(a,d,d.dot(d) == 0 ? 0 : 1/d.dot(d));
        }
        double distance2(double x,double y,double z) {
            double ax=x-start.x, ay=y-start.y, az=z-start.z;
            double t=Math.clamp((ax*delta.x + ay*delta.y + az*delta.z)*inverseLength2,0,1);
            return square(ax-t*delta.x) + square(ay-t*delta.y) + square(az-t*delta.z);
        }
    }

    private final Segment bore, bridge;
    private final double radius, outer2, inner2;
    private final int[] low = new int[3], size = new int[3];
    private final int axis;
    private final boolean reverse;
    private int index;

    public BoreStroke(Point start, Point end, double radius, BoreStroke prior) {
        if (!(radius>0 && radius<=4) || start.distance2(end)>144.000001)
            throw new IllegalArgumentException("Invalid local contact");
        this.radius=radius;
        outer2=square(radius+HALF_DIAGONAL);
        inner2=square(Math.max(0,radius-HALF_DIAGONAL));
        bore=Segment.of(start,end);
        Point from=start;
        if (prior!=null && prior.complete() && prior.radius==radius
                && prior.bore.start.distance2(start)<=square(radius*2)
                && prior.bore.delta.dot(bore.delta)*Math.sqrt(prior.bore.inverseLength2*bore.inverseLength2)>.965)
            from=prior.bore.start;
        bridge=from.distance2(start)<1e-12 ? null : Segment.of(from,start);
        bounds(0,from.x,start.x,end.x);
        bounds(1,from.y,start.y,end.y);
        bounds(2,from.z,start.z,end.z);
        var d=bore.delta;
        axis=Math.abs(d.x)>=Math.max(Math.abs(d.y),Math.abs(d.z)) ? 0 : Math.abs(d.y)>=Math.abs(d.z) ? 1 : 2;
        reverse=(axis==0 ? d.x : axis==1 ? d.y : d.z)<0;
    }

    private static double square(double x) { return x*x; }

    private void bounds(int i,double a,double b,double c) {
        low[i]=(int)Math.floor(Math.min(a,Math.min(b,c))-radius);
        size[i]=(int)Math.floor(Math.max(a,Math.max(b,c))+radius)-low[i]+1;
    }

    public boolean complete() { return index>=size[0]*size[1]*size[2]; }
    public boolean joined() { return bridge!=null; }
    public int visited() { return index; }

    /** Dominant axis last so each cross section advances from the near end. */
    public int coordinate(int i) {
        int u=(axis+1)%3, v=(axis+2)%3;
        if (i==u) return low[i]+index%size[u];
        if (i==v) return low[i]+index/size[u]%size[v];
        int k=index/(size[u]*size[v]);
        return low[i]+(reverse ? size[i]-1-k : k);
    }
    public void advance() { if (!complete()) index++; }

    private double distance2(double x,double y,double z) {
        double d=bore.distance2(x,y,z);
        return bridge==null ? d : Math.min(d,bridge.distance2(x,y,z));
    }

    /** Material outside the swept region. Full interior and exterior bypass all 64 samples. */
    public long keep(int x,int y,int z) {
        double d=distance2(x+.5,y+.5,z+.5);
        if (d>outer2) return MicroGrid.FULL;
        if (d<inner2) return MicroGrid.EMPTY;
        long mask=0;
        for (int bit=0;bit<64;bit++) {
            if (distance2(x+((bit&3)+.5)*.25, y+((bit>>>4)+.5)*.25, z+((bit>>>2&3)+.5)*.25)
                    >radius*radius) mask |= 1L<<bit;
        }
        return mask;
    }
}
