package com.terminaldetector.drmd.physics.collision;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import java.util.*;

/** One rigid body's immutable local geometry. Greedy cuboids preserve holes; BVH is built on shape changes. */
public final class CompoundCollider {
    public static final int MAX_CELLS=32768;
    public record Cell(int x,int y,int z) {}
    public record RayHit(double fraction,Vec3 point,Vec3 normal,boolean inside) {}
    private record Node(BodyBounds bounds,Node left,Node right,int box) {}
    private final List<BodyBounds> boxes;
    private final List<CompoundCollider> parts;
    private final Node root;
    public CompoundCollider(Collection<BodyBounds> bounds) {
        if(bounds.size()>MAX_CELLS)throw new IllegalArgumentException("collider geometry budget");
        parts=null;boxes=List.copyOf(bounds);
        root=build(boxes);
    }
    private CompoundCollider(Collection<CompoundCollider> children,boolean directory) {
        parts=children.stream().filter(c->c.root!=null).toList();
        boxes=parts.stream().map(c->c.root.bounds).toList();
        root=build(boxes);
    }
    /** Immutable directory over reusable section BVHs. Old BodyMotion snapshots retain their
     * exact geometry while an edit replaces only the affected sections. */
    public static CompoundCollider sections(Collection<CompoundCollider> children) {
        return new CompoundCollider(children,true);
    }
    public List<BodyBounds> boxes(){return parts==null?boxes:parts.stream().flatMap(c->c.boxes().stream()).toList();}
    public int sectionCount(){return parts==null?(root==null?0:1):parts.size();}
    public Optional<BodyBounds> bounds(){return root==null?Optional.empty():Optional.of(root.bounds);}
    public static CompoundCollider cells(Collection<Cell> source) {
        return new CompoundCollider(mergedCells(source));
    }

    /** Exact greedy cuboids, also used to bake distant hull silhouettes without building a physics BVH. */
    public static List<BodyBounds> mergedCells(Collection<Cell> source) {
        if(source.size()>MAX_CELLS)throw new IllegalArgumentException("collider cell budget");
        var remaining=new TreeSet<Cell>(Comparator.comparingInt(Cell::x).thenComparingInt(Cell::y).thenComparingInt(Cell::z));
        for(Cell c:source) {
            if(Math.abs((long)c.x)>8192 || Math.abs((long)c.y)>8192 || Math.abs((long)c.z)>8192 || !remaining.add(c))
                throw new IllegalArgumentException("duplicate or out-of-bounds collider cell");
        }
        var boxes=new ArrayList<BodyBounds>();
        while(!remaining.isEmpty()) {
            Cell c=remaining.first();int x1=c.x+1,y1=c.y+1,z1=c.z+1;
            while(remaining.contains(new Cell(x1,c.y,c.z)))x1++;
            while(plane(remaining,c.x,x1,y1,y1+1,c.z))y1++;
            while(plane(remaining,c.x,x1,c.y,y1,z1))z1++;
            for(int x=c.x;x<x1;x++)for(int y=c.y;y<y1;y++)for(int z=c.z;z<z1;z++)remaining.remove(new Cell(x,y,z));
            boxes.add(new BodyBounds(new Vec3(c.x,c.y,c.z),new Vec3(x1,y1,z1)));
        }
        return List.copyOf(boxes);
    }
    private static boolean plane(Set<Cell> cells,int x0,int x1,int y0,int y1,int z) {
        for(int x=x0;x<x1;x++)for(int y=y0;y<y1;y++)if(!cells.contains(new Cell(x,y,z)))return false;
        return true;
    }
    // A flight snapshot may contain thousands of boxes from carved and smoothed ground.
    // Sort by centre once per axis, breaking ties in original order. At each split, stably
    // partition the other two orders. No lists or comparator vectors per interior node.
    private static Node build(List<BodyBounds> boxes) {
        if (boxes.isEmpty()) return null;
        if (boxes.size()==1) return new Node(boxes.getFirst(),null,null,0);
        return new Builder(boxes).split(0,boxes.size());
    }

    private static final class Builder {
        private final List<BodyBounds> boxes;
        private final int[][] order;
        private final int[] scratch;
        private final boolean[] left;

        Builder(List<BodyBounds> boxes) {
            this.boxes=boxes;
            int n=boxes.size();
            order=new int[3][n];
            scratch=new int[n];
            left=new boolean[n];
            double[] centres=new double[n];
            for (int axis=0;axis<3;axis++) {
                int[] ids=order[axis];
                for (int i=0;i<n;i++) {
                    ids[i]=i;
                    var b=boxes.get(i);
                    double min=BodyBounds.component(b.min(),axis);
                    centres[i]=min+(BodyBounds.component(b.max(),axis)-min)*.5;
                }
                sort(ids,centres,0,n);
            }
        }

        private void sort(int[] ids,double[] key,int start,int end) {
            if (end-start<2) return;
            int mid=(start+end)>>>1;
            sort(ids,key,start,mid);
            sort(ids,key,mid,end);
            if (Double.compare(key[ids[mid-1]],key[ids[mid]])<=0) return;
            int l=start,r=mid;
            for (int i=start;i<end;i++) {
                boolean takeLeft=r==end || l<mid && Double.compare(key[ids[l]],key[ids[r]])<=0;
                scratch[i]=takeLeft?ids[l++]:ids[r++];
            }
            System.arraycopy(scratch,start,ids,start,end-start);
        }

        private Node split(int start,int end) {
            int id=order[0][start];
            var first=boxes.get(id);
            if (end-start==1) return new Node(first,null,null,id);
            double x0=first.min().x(),y0=first.min().y(),z0=first.min().z();
            double x1=first.max().x(),y1=first.max().y(),z1=first.max().z();
            for (int i=start+1;i<end;i++) {
                var b=boxes.get(order[0][i]);
                x0=Math.min(x0,b.min().x());y0=Math.min(y0,b.min().y());z0=Math.min(z0,b.min().z());
                x1=Math.max(x1,b.max().x());y1=Math.max(y1,b.max().y());z1=Math.max(z1,b.max().z());
            }
            var bounds=new BodyBounds(new Vec3(x0,y0,z0),new Vec3(x1,y1,z1));
            double dx=x1-x0,dy=y1-y0,dz=z1-z0;
            int axis=dx>=dy&&dx>=dz?0:dy>=dz?1:2;
            // Use the lower half for odd counts, including at nonzero offsets.
            int mid=(start+end)>>>1;
            for (int i=start;i<end;i++) left[order[axis][i]]=i<mid;
            for (int a=0;a<3;a++) {
                if (a==axis) continue;
                int[] ids=order[a];
                int l=start,r=mid;
                for (int i=start;i<end;i++) {
                    int next=ids[i];
                    scratch[left[next]?l++:r++]=next;
                }
                System.arraycopy(scratch,start,ids,start,end-start);
            }
            return new Node(bounds,split(start,mid),split(mid,end),-1);
        }
    }
    boolean intersectsTerrainBounds(TerrainOverlapProbe probe) {
        return root != null && probe.intersects(root.bounds);
    }

    BodyBounds firstTerrainHit(TerrainOverlapProbe probe) {
        return terrainHit(root,probe);
    }

    // Preserve the leaf order of query() for attribution of the first impact.
    private BodyBounds terrainHit(Node node,TerrainOverlapProbe probe) {
        if (node.box>=0) {
            if (parts!=null) return parts.get(node.box).firstTerrainHit(probe);
            return probe.penetrates(node.bounds) ? node.bounds : null;
        }
        if (probe.intersects(node.left.bounds)) {
            var hit=terrainHit(node.left,probe);
            if (hit!=null) return hit;
        }
        return probe.intersects(node.right.bounds) ? terrainHit(node.right,probe) : null;
    }

    public List<BodyBounds> query(BodyBounds area) {
        var hits=new ArrayList<BodyBounds>();query(root,area,hits);return List.copyOf(hits);
    }
    private void query(Node node,BodyBounds area,List<BodyBounds> hits) {
        if(node==null || !node.bounds.intersects(area))return;
        if(node.box>=0){if(parts==null)hits.add(boxes.get(node.box));else {var child=parts.get(node.box);child.query(child.root,area,hits);}}
        else{query(node.left,area,hits);query(node.right,area,hits);}
    }
    public Optional<RayHit> raycast(Vec3 from,Vec3 to) {
        BodyBounds.finite(from);BodyBounds.finite(to);
        RayHit[] best={null};ray(root,from,to.minus(from),best);return Optional.ofNullable(best[0]);
    }
    private void ray(Node node,Vec3 from,Vec3 delta,RayHit[] best) {
        if(node==null)return;
        var boundsHit=rayBox(node.bounds,from,delta);
        if(boundsHit==null || best[0]!=null && boundsHit.fraction>=best[0].fraction)return;
        if(node.box>=0){if(parts==null)best[0]=boundsHit;else {var child=parts.get(node.box);child.ray(child.root,from,delta,best);}}
        else{ray(node.left,from,delta,best);ray(node.right,from,delta,best);}
    }
    public static Optional<RayHit> raycastBox(BodyBounds bounds,Vec3 from,Vec3 to) {
        BodyBounds.finite(from);BodyBounds.finite(to);return Optional.ofNullable(rayBox(bounds,from,to.minus(from)));
    }
    private static RayHit rayBox(BodyBounds b,Vec3 from,Vec3 delta) {
        double enter=0,exit=1;Vec3 normal=new Vec3(0,0,0);boolean inside=true;
        for(int axis=0;axis<3;axis++) {
            double p=BodyBounds.component(from,axis),v=BodyBounds.component(delta,axis),lo=BodyBounds.component(b.min(),axis),hi=BodyBounds.component(b.max(),axis);
            inside &= p>=lo && p<=hi;
            if(Math.abs(v)<1e-12){if(p<lo || p>hi)return null;continue;}
            double near=(lo-p)/v,far=(hi-p)/v,sign=v>0?-1:1;
            if(near>far){double swap=near;near=far;far=swap;}
            if(near>enter){enter=near;normal=axis==0?new Vec3(sign,0,0):axis==1?new Vec3(0,sign,0):new Vec3(0,0,sign);}
            exit=Math.min(exit,far);if(enter>exit)return null;
        }
        return new RayHit(enter,from.plus(delta.scaled(enter)),inside?new Vec3(0,0,0):normal,inside);
    }
}
