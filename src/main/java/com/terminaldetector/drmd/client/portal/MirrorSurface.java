package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.world.portal.mirror.MirrorEdges;
import com.terminaldetector.drmd.world.portal.mirror.MirrorCubeBlock;
import com.terminaldetector.drmd.world.portal.mirror.MirrorPanelBlock;
import net.minecraft.util.math.*;
import java.util.*;

/** Edge-connected, coplanar panes share one camera/render, including non-rectangular surfaces. */
public final class MirrorSurface {
    private final List<MirrorScanner.MirrorFace> panes;
    private final List<PortalTransform.Vec3[]> apertures;
    public MirrorSurface(List<MirrorScanner.MirrorFace> panes) {
        this.panes=List.copyOf(panes);this.apertures=buildApertures();
    }
    public List<MirrorScanner.MirrorFace> panes() {return panes;}
    public List<PortalTransform.Vec3[]> apertures() {return apertures;}
    public MirrorScanner.MirrorFace anchor() {return panes.getFirst();}
    public boolean cube() {return anchor().kind() instanceof MirrorCubeBlock;}
    public boolean frameless() {return cube() || anchor().kind() instanceof MirrorPanelBlock;}
    public boolean prism() {return anchor().kind() instanceof MirrorCubeBlock c && c.prismatic();}
    public boolean faces(Vec3d eye) {
        var face=anchor();
        return eye.subtract(face.planePoint()).dotProduct(face.normal())>0;
    }
    public static List<MirrorSurface> join(List<MirrorScanner.MirrorFace> faces) {
        // A cube may contribute six independent faces at exactly the same position.
        var byDirection=new EnumMap<Direction,Map<BlockPos,MirrorScanner.MirrorFace>>(Direction.class);
        for(var face:faces) byDirection.computeIfAbsent(face.facing(),k->new HashMap<>()).put(face.pos(),face);
        var result=new ArrayList<MirrorSurface>();
        // Stable across hash/chunk map iteration and after a split/reload.
        var ordered=new ArrayList<>(faces);
        ordered.sort(Comparator.comparingInt((MirrorScanner.MirrorFace f)->f.pos().getX())
                .thenComparingInt(f->f.pos().getY()).thenComparingInt(f->f.pos().getZ()).thenComparing(MirrorScanner.MirrorFace::facing));
        for(var seed:ordered) {
            var remaining=byDirection.get(seed.facing());
            if(remaining.remove(seed.pos())==null)continue;
            var panes=new ArrayList<MirrorScanner.MirrorFace>();
            var pending=new ArrayDeque<MirrorScanner.MirrorFace>();pending.add(seed);
            var sides=MirrorEdges.directions(seed.facing());
            while(!pending.isEmpty()) {
                var face=pending.removeFirst();panes.add(face);
                for(var direction:sides) {
                    var neighbour=remaining.get(face.pos().offset(direction));
                    if(neighbour!=null && neighbour.facing()==seed.facing() && neighbour.kind()==seed.kind()) {
                        remaining.remove(neighbour.pos());pending.addLast(neighbour);
                    }
                }
            }
            result.add(new MirrorSurface(panes));
        }
        return List.copyOf(result);
    }
    public double squaredDistance(Vec3d camera) {
        double distance=Double.POSITIVE_INFINITY;
        for(var pane:panes)distance=Math.min(distance,camera.squaredDistanceTo(pane.planePoint()));
        return distance;
    }
    /** Each pane reaches its joined neighbours; only boundary edges retain a 2/16 frame. */
    private List<PortalTransform.Vec3[]> buildApertures() {
        if (frameless()) return cubeApertures(panes);
        var positions=new HashSet<BlockPos>();for(var pane:panes)positions.add(pane.pos());
        var result=new ArrayList<PortalTransform.Vec3[]>();
        for(var pane:panes) {
            var d=MirrorEdges.directions(pane.facing());
            double loU=positions.contains(pane.pos().offset(d[0]))?-.5:-.375;
            double hiU=positions.contains(pane.pos().offset(d[1]))?.5:.375;
            double loV=positions.contains(pane.pos().offset(d[2]))?-.5:-.375;
            double hiV=positions.contains(pane.pos().offset(d[3]))?.5:.375;
            var u=Vec3d.of(d[1].getVector());var v=Vec3d.of(d[3].getVector());
            // Just in front of the backing face, behind the frame.
            var c=pane.planePoint().add(pane.normal().multiply(.002));
            result.add(new PortalTransform.Vec3[]{point(c,u,v,loU,loV),point(c,u,v,hiU,loV),
                    point(c,u,v,hiU,hiV),point(c,u,v,loU,hiV)});
        }
        return result;
    }
    /** Merge full tiles into exact rectangles. A cut through a wall leaves a real opening. */
    static List<PortalTransform.Vec3[]> cubeApertures(List<MirrorScanner.MirrorFace> panes) {
        var tiles=new HashSet<BlockPos>();
        for (var face:panes) tiles.add(face.pos());
        var sides=MirrorEdges.directions(panes.getFirst().facing());
        var u=Vec3d.of(sides[1].getVector());
        var v=Vec3d.of(sides[3].getVector());
        var result=new ArrayList<PortalTransform.Vec3[]>();
        for (var face:panes) {
            var start=face.pos();
            if (!tiles.remove(start)) continue;
            int width=1,height=1;
            while (tiles.remove(start.offset(sides[1],width))) width++;
            rows: while (true) {
                var row=start.offset(sides[3],height);
                for (int x=0;x<width;x++) if (!tiles.contains(row.offset(sides[1],x))) break rows;
                for (int x=0;x<width;x++) tiles.remove(row.offset(sides[1],x));
                height++;
            }
            var c=face.planePoint().add(face.normal().multiply(.002));
            result.add(new PortalTransform.Vec3[]{point(c,u,v,-.5,-.5),point(c,u,v,width-.5,-.5),
                    point(c,u,v,width-.5,height-.5),point(c,u,v,-.5,height-.5)});
        }
        return List.copyOf(result);
    }
    private static PortalTransform.Vec3 point(Vec3d c,Vec3d u,Vec3d v,double a,double b) {
        var p=c.add(u.multiply(a)).add(v.multiply(b));return new PortalTransform.Vec3(p.x,p.y,p.z);
    }
}
