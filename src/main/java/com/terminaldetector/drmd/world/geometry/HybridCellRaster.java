package com.terminaldetector.drmd.world.geometry;
import com.terminaldetector.drmd.hyrender.render.QuarterFaces;
import java.util.BitSet;
import java.util.List;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;

/** Fixed-domain conservative voxelization of the SAME quarter-cell face triangles used by the mesh.
 * Twelve centre-to-face tetrahedra close each cell; diagonal/curved clearance is not filled by its AABB.
 * This remains a 1/16 collider, not an exact triangle-contact engine. */
public final class HybridCellRaster {
    public static final int SIZE=32;
    public static final double MIN=-.5,PITCH=1d/16,MAX=1.5;
    private static final int[][] QUADS={{2,0,1,3},{4,6,7,5},{5,1,0,4},{6,2,3,7},{4,0,2,6},{7,3,1,5}};
    private HybridCellRaster(){}
    public static int index(int x,int y,int z){return (y*SIZE+z)*SIZE+x;}
    public static BitSet raster(List<HybridMesh.Cell> cells) {
        if(cells.size()>64)throw new IllegalArgumentException("quarter cell cap64");
        return raster(cells, null, 0);
    }

    /** Walk only occupied lattice cells. The production path never materializes
     * Cell, ArrayList or immutable vertex lists for individual subvoxels. */
    public static BitSet raster(HybridMesh mesh) {
        return raster(null, mesh, mesh.occupancy());
    }

    /** Exact top of the 1/16 movement grid. Every tetrahedron is bounded
     * by its eight cell vertices. Rasterize a cell touching the highest vertex
     * as a witness. Only accept a hit on the upper bound, otherwise retain
     * the ordinary SAT path for flat degeneracies and rounding ties. */
    public static double pathHeight(HybridMesh mesh) {
        if (mesh.unwarpedFullCube()) return 1;
        if (mesh.occupancy() == -1L) {
            double max = Double.NEGATIVE_INFINITY;
            int cell = 0;
            for (int y=4; y>=0; y--) for (int z=0; z<=4; z++) for (int x=0; x<=4; x++) {
                var point = mesh.vertex(x,y,z);
                check(point);
                if (point.y() > max) {
                    max = point.y();
                    cell = Math.min(x,3) + 4*Math.min(z,3) + 16*Math.min(y,3);
                }
            }
            int top = upper(max);
            int length = raster(null,mesh,1L << cell).length();
            if (length > 0 && (length-1)/(SIZE*SIZE)+1 == top) return MIN + top*PITCH;
        }
        int length = raster(mesh).length();
        return length==0 ? 0 : MIN + ((length-1)/(SIZE*SIZE)+1)*PITCH;
    }

    private static BitSet raster(List<HybridMesh.Cell> cells, HybridMesh mesh, long rest) {
        var result = new BitSet(SIZE*SIZE*SIZE);
        Tetra scratch = null;
        var points = new Point[8];
        int cellIndex = 0;
        while (mesh == null ? cellIndex < cells.size() : rest != 0) {
            if (mesh == null) {
                cells.get(cellIndex++).vertices().toArray(points);
            } else {
                int bit = Long.numberOfTrailingZeros(rest);
                rest &= rest-1;
                readCell(mesh, bit, points);
            }
            double x0=MAX,y0=MAX,z0=MAX,x1=MIN,y1=MIN,z1=MIN,sx=0,sy=0,sz=0;
            for (var p:points) {
                check(p);
                x0=Math.min(x0,p.x()); x1=Math.max(x1,p.x());
                y0=Math.min(y0,p.y()); y1=Math.max(y1,p.y());
                z0=Math.min(z0,p.z()); z1=Math.max(z1,p.z());
                sx+=p.x(); sy+=p.y(); sz+=p.z();
            }
            if (axisAligned(points,x0,y0,z0,x1,y1,z1)) {
                int ax=lower(x0),ay=lower(y0),az=lower(z0),bx=upper(x1),by=upper(y1),bz=upper(z1);
                for(int y=ay;y<by;y++)for(int z=az;z<bz;z++)result.set(index(ax,y,z),index(bx,y,z));
                continue;
            }
            var centre = new Point(sx*.125,sy*.125,sz*.125);
            if (scratch == null) scratch = new Tetra();
            for (var q:QUADS) {
                scratch.fill(result,centre,points[q[0]],points[q[1]],points[q[2]]);
                scratch.fill(result,centre,points[q[2]],points[q[3]],points[q[0]]);
            }
        }
        return result;
    }

    private static void readCell(HybridMesh mesh, int bit, Point[] points) {
        int bx=bit&3, by=bit>>>4, bz=bit>>>2&3;
        for (int i=0; i<8; i++) {
            points[i]=mesh.vertex(bx+(i&1), by+(i>>>2), bz+(i>>>1&1));
        }
    }
    /**
     * The movement raster deliberately covers every touched 1/16 box. A ray
     * through the empty part of such a box must not select or carve it. Keep
     * only lattice sites on the closed shell, never a triangle list or a
     * mutable mesh. Planar merged patches have the same quarter boundaries.
     */
    static final class Surface {
        private static final double EPS = 1e-9;
        private final Point[] sites = new Point[125];
        private final long[] faces = new long[6];
        private static int site(int bit, int vertex) {
            return ((bit >>> 4) + (vertex >>> 2)) * 25
                    + ((bit >>> 2 & 3) + (vertex >>> 1 & 1)) * 5 + (bit & 3) + (vertex & 1);
        }

        Surface(HybridMesh mesh) {
            long cells = mesh.occupancy();
            for (int d = 0; d < 6; d++) {
                // Remove shared faces within the block. A neighbour can hide a
                // face visually but the local solid must close for inside tests.
                long exposed = QuarterFaces.exposed(cells, 0, d);
                faces[d] = exposed;
                for (long bits = exposed; bits != 0; bits &= bits-1) {
                    int bit = Long.numberOfTrailingZeros(bits);
                    for (int vertex : QUADS[d]) {
                        int i = site(bit, vertex);
                        if (sites[i] == null) sites[i] = mesh.vertex(i%5, i/25, i/5%5);
                    }
                }
            }
        }

        /** First intersection of a finite segment in block-local coordinates.
         * A first exit on the extended ray means the origin was in matter,
         * even when both ends are inside. Only an entry owns an editable bit. */
        Hit trace(double x, double y, double z, double dx, double dy, double dz) {
            double length2 = dx*dx + dy*dy + dz*dz;
            if (!(length2 >= 1e-7) || !Double.isFinite(length2) || !Double.isFinite(x+y+z)) return null;
            double length = Math.sqrt(length2);
            dx /= length; dy /= length; dz /= length;
            double nearest = Double.POSITIVE_INFINITY, nx=0, ny=0, nz=0;
            boolean inside = false;
            long owner = 0;
            for (int d=0; d<6; d++) {
                int[] quad = QUADS[d];
                for (long bits=faces[d]; bits!=0; bits&=bits-1) {
                    int bit = Long.numberOfTrailingZeros(bits);
                    Point a = sites[site(bit,quad[0])];
                    double ox=x-a.x(), oy=y-a.y(), oz=z-a.z();
                    // HyRender emits 0,1,2 and 0,2,3, including warped quads.
                    for (int i=1; i<=2; i++) {
                        Point b=sites[site(bit,quad[i])], c=sites[site(bit,quad[i+1])];
                        double ux=b.x()-a.x(), uy=b.y()-a.y(), uz=b.z()-a.z();
                        double vx=c.x()-a.x(), vy=c.y()-a.y(), vz=c.z()-a.z();
                        double px=dy*vz-dz*vy, py=dz*vx-dx*vz, pz=dx*vy-dy*vx;
                        double det=ux*px+uy*py+uz*pz;
                        if (Math.abs(det)<1e-14) continue;
                        double u=(ox*px+oy*py+oz*pz)/det;
                        if (u < -EPS || u > 1+EPS) continue;
                        double qx=oy*uz-oz*uy, qy=oz*ux-ox*uz, qz=ox*uy-oy*ux;
                        double v=(dx*qx+dy*qy+dz*qz)/det;
                        if (v < -EPS || u+v > 1+EPS) continue;
                        double t=(vx*qx+vy*qy+vz*qz)/det;
                        if (t < -EPS || (t<=EPS && det<0)) continue;
                        if (t>nearest+EPS) continue;
                        // Prefer the incoming face on a grazing edge. Within
                        // each orientation ties go to the first occupied bit.
                        if (t>=nearest-EPS && (!inside || det<0)) continue;
                        nearest=Math.max(0,t);
                        inside=det<0;
                        owner=1L<<bit;
                        nx=uy*vz-uz*vy; ny=uz*vx-ux*vz; nz=ux*vy-uy*vx;
                    }
                }
            }
            if (owner==0) return null;
            if (inside) return new Hit(0,0,-dx,-dy,-dz);
            if (nearest>length) return null;
            double norm=Math.sqrt(nx*nx+ny*ny+nz*nz);
            return new Hit(nearest/length,owner,nx/norm,ny/norm,nz/norm);
        }
    }

    record Hit(double fraction, long owner, double nx, double ny, double nz) {}

    /**
     * Invert a hit on the collision raster. A curved corner can move across one or
     * more quarter boundaries. Only a cell contributing to the actual touched
     * 1/16 voxel may be selected. Overlapping raster shells prefer the nearest
     * warped centre, then the lowest bit. No second world-scale shape cache.
     */
    public static long ownerAt(HybridMesh mesh, long occupied, double x, double y, double z) {
        if (!(x >= MIN && x < MAX && y >= MIN && y < MAX && z >= MIN && z < MAX)) return 0;
        int ix = lower(x), iy = lower(y), iz = lower(z);
        double x0 = MIN + ix * PITCH, y0 = MIN + iy * PITCH, z0 = MIN + iz * PITCH;
        double nearest = Double.POSITIVE_INFINITY;
        long owner = 0;
        var points = new Point[8];
        var scratch = new Tetra();
        for (long rest = occupied; rest != 0; rest &= rest - 1) {
            int bit = Long.numberOfTrailingZeros(rest);
            readCell(mesh, bit, points);
            double loX = MAX, loY = MAX, loZ = MAX, hiX = MIN, hiY = MIN, hiZ = MIN;
            double sx = 0, sy = 0, sz = 0;
            for (int i = 0; i < 8; i++) {
                Point p = points[i];
                loX = Math.min(loX,p.x()); loY = Math.min(loY,p.y()); loZ = Math.min(loZ,p.z());
                hiX = Math.max(hiX,p.x()); hiY = Math.max(hiY,p.y()); hiZ = Math.max(hiZ,p.z());
                sx += p.x(); sy += p.y(); sz += p.z();
            }
            if (hiX <= x0 || hiY <= y0 || hiZ <= z0
                    || loX >= x0+PITCH || loY >= y0+PITCH || loZ >= z0+PITCH) continue;
            var centre = new Point(sx/8,sy/8,sz/8);
            double dx = centre.x()-x, dy = centre.y()-y, dz = centre.z()-z;
            double distance = dx*dx + dy*dy + dz*dz;
            if (distance >= nearest) continue;
            boolean covers = axisAligned(points,loX,loY,loZ,hiX,hiY,hiZ);
            if (!covers) {
                for (var q : QUADS) {
                    if (scratch.covers(ix,iy,iz,centre,points[q[0]],points[q[1]],points[q[2]])
                            || scratch.covers(ix,iy,iz,centre,points[q[2]],points[q[3]],points[q[0]])) {
                        covers = true;
                        break;
                    }
                }
            }
            if (covers) {
                nearest = distance;
                owner = 1L << bit;
            }
        }
        return owner;
    }

    private static boolean axisAligned(Point[] p,double x0,double y0,double z0,double x1,double y1,double z1){
        for(int y=0;y<2;y++)for(int z=0;z<2;z++)for(int x=0;x<2;x++){
            var v=p[(y*2+z)*2+x];if(v.x()!=(x==0?x0:x1)||v.y()!=(y==0?y0:y1)||v.z()!=(z==0?z0:z1))return false;
        }return true;
    }
    /**
     * Rasterize one tetrahedron at a time into the union. Each call owns the
     * scratch space, so generation and physics never share mutable projections.
     * There are three box axes, six edges crossed with three axes, and four faces.
     */
    private static final class Tetra {
        private static final int STRIDE=6;
        private final double[] axes=new double[22*STRIDE];
        private final Point[] p=new Point[4];
        private int used, rowEnd;

        // The first three SAT axes are the box axes. Clip them directly,
        // before building the edge and face projections. Adjacent tetrahedra
        // often find every voxel in their bounds occupied already.
        private static double min(double a,double b,double c,double d) {
            double ab=a<b?a:b, cd=c<d?c:d;
            return ab<cd?ab:cd;
        }
        private static double max(double a,double b,double c,double d) {
            double ab=a>b?a:b, cd=c>d?c:d;
            return ab>cd?ab:cd;
        }

        // Up to 768 tetrahedra per damaged block. Keep edge and face
        // vectors as scalars, in the same order as the separating axes.
        boolean prepare(Point a,Point b,Point c,Point d) {
            double abx=b.x()-a.x(), aby=b.y()-a.y(), abz=b.z()-a.z();
            double acx=c.x()-a.x(), acy=c.y()-a.y(), acz=c.z()-a.z();
            double adx=d.x()-a.x(), ady=d.y()-a.y(), adz=d.z()-a.z();
            double nx=acy*adz-acz*ady, ny=acz*adx-acx*adz, nz=acx*ady-acy*adx;
            if (Math.abs(abx*nx+aby*ny+abz*nz)<=1e-15) return false;
            p[0]=a; p[1]=b; p[2]=c; p[3]=d;
            used=0;
            double bcx=c.x()-b.x(), bcy=c.y()-b.y(), bcz=c.z()-b.z();
            double bdx=d.x()-b.x(), bdy=d.y()-b.y(), bdz=d.z()-b.z();
            double cdx=d.x()-c.x(), cdy=d.y()-c.y(), cdz=d.z()-c.z();
            axis(0,abz,-aby); axis(0,acz,-acy); axis(0,adz,-ady);
            axis(0,bcz,-bcy); axis(0,bdz,-bdy); axis(0,cdz,-cdy);
            rowEnd=used;
            // The triangle opposite the centre is the exterior surface.
            // Reject boxes behind it before testing the interior diagonals.
            face(bcx,bcy,bcz,bdx,bdy,bdz);
            face(abx,aby,abz,acx,acy,acz);
            face(abx,aby,abz,adx,ady,adz);
            axis(nx,ny,nz);
            edgeAxes(abx,aby,abz); edgeAxes(acx,acy,acz); edgeAxes(adx,ady,adz);
            edgeAxes(bcx,bcy,bcz); edgeAxes(bdx,bdy,bdz); edgeAxes(cdx,cdy,cdz);
            return true;
        }
        private void edgeAxes(double x,double y,double z) {
            axis(-z,0,x);
            axis(y,-x,0);
        }
        private void face(double ax,double ay,double az,double bx,double by,double bz) {
            axis(ay*bz-az*by,az*bx-ax*bz,ax*by-ay*bx);
        }

        private static boolean inside(int i,double a,double b,double c,double d) {
            double mid=centre(i);
            return mid+PITCH*.5>min(a,b,c,d)+1e-12 && mid-PITCH*.5<max(a,b,c,d)-1e-12;
        }
        boolean covers(int x,int y,int z,Point a,Point b,Point c,Point d) {
            return inside(x,a.x(),b.x(),c.x(),d.x()) && inside(y,a.y(),b.y(),c.y(),d.y())
                    && inside(z,a.z(),b.z(),c.z(),d.z()) && prepare(a,b,c,d)
                    && intersects(centre(x),centre(y),centre(z),0,used);
        }
        void fill(BitSet result,Point a,Point b,Point c,Point d){
            int ax=first(min(a.x(),b.x(),c.x(),d.x())),bx=limit(max(a.x(),b.x(),c.x(),d.x()));
            int ay=first(min(a.y(),b.y(),c.y(),d.y())),by=limit(max(a.y(),b.y(),c.y(),d.y()));
            int az=first(min(a.z(),b.z(),c.z(),d.z())),bz=limit(max(a.z(),b.z(),c.z(),d.z()));
            if (ax>=bx || ay>=by || az>=bz) return;
            boolean ready=false;
            for(int y=ay;y<by;y++)for(int z=az;z<bz;z++){
                int end=index(bx,y,z),bit=result.nextClearBit(index(ax,y,z));
                if(bit>=end)continue;
                if(!ready) {
                    if(!prepare(a,b,c,d)) return;
                    ready=true;
                }
                double cy=centre(y),cz=centre(z);
                if(!intersects(0,cy,cz,0,rowEnd))continue;
                for(;bit<end;bit=result.nextClearBit(bit+1)){
                    if(intersects(centre(bit & (SIZE-1)),cy,cz,rowEnd,used))result.set(bit);
                }
            }
        }
        private static double centre(int i){return MIN+(i+.5)*PITCH;}
        private int first(double lo){
            int i=lower(lo);
            return centre(i)+PITCH*.5<=lo+1e-12 ? i+1 : i;
        }
        private int limit(double hi){
            int i=upper(hi);
            return centre(i-1)-PITCH*.5>=hi-1e-12 ? i-1 : i;
        }
        private void axis(double x,double y,double z){
            double scale=Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)));
            if(scale<1e-15)return;
            double inverse=1/scale;
            if ((x==0 && y==0 || x==0 && z==0 || y==0 && z==0) && scale*inverse==1) return;
            x*=inverse;y*=inverse;z*=inverse;
            // Only remove exact duplicates of a box axis. An almost
            // axis-aligned normal can still exclude a thin diagonal sliver.
            double extent=Math.abs(x)+Math.abs(y)+Math.abs(z);
            double a=x*p[0].x()+y*p[0].y()+z*p[0].z();
            double b=x*p[1].x()+y*p[1].y()+z*p[1].z();
            double c=x*p[2].x()+y*p[2].y()+z*p[2].z();
            double d=x*p[3].x()+y*p[3].y()+z*p[3].z();
            double low=min(a,b,c,d), high=max(a,b,c,d);
            axes[used++]=x;axes[used++]=y;axes[used++]=z;
            axes[used++]=low+1e-12;axes[used++]=high-1e-12;
            axes[used++]=PITCH*.5*extent;
        }
        boolean intersects(double x,double y,double z,int start,int end){
            for(int i=start;i<end;i+=STRIDE){
                double centre=axes[i]*x+axes[i+1]*y+axes[i+2]*z;
                double radius=axes[i+5];
                if(centre+radius<=axes[i+3]||centre-radius>=axes[i+4])return false;
            }
            return true;
        }
    }
    private static int lower(double v){return (int)Math.floor((v-MIN)/PITCH);}
    private static int upper(double v){return (int)Math.ceil((v-MIN)/PITCH);}
    private static void check(Point p){if(!Double.isFinite(p.x())||!Double.isFinite(p.y())||!Double.isFinite(p.z())||p.x()<MIN||p.y()<MIN||p.z()<MIN||p.x()>MAX||p.y()>MAX||p.z()>MAX)throw new IllegalArgumentException("hybrid vertex outside bounded collider");}
}
