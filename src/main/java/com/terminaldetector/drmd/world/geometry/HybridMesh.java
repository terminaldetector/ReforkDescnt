package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.hyrender.render.QuarterFaces;
import java.util.ArrayList;
import java.util.List;

/** Shared surface-net corner field, interpolated onto the quarter-cell damage lattice. */
public final class HybridMesh {
    public enum LogAxis {NONE, X, Y, Z}
    public record Block(long mask, boolean organic, boolean anchor, boolean occludes,
                        List<com.terminaldetector.drmd.world.micro.ThermalBore> bores, LogAxis logAxis,
                        HybridMaterialPolicy.Relief relief, boolean rigid, boolean fluid) {
        public Block(long mask, boolean organic, boolean anchor, boolean occludes,
                     List<com.terminaldetector.drmd.world.micro.ThermalBore> bores, LogAxis logAxis,
                     HybridMaterialPolicy.Relief relief, boolean rigid) {
            this(mask, organic, anchor, occludes, bores, logAxis, relief, rigid, false);
        }
        public Block(long mask, boolean organic, boolean anchor, boolean occludes,
                     List<com.terminaldetector.drmd.world.micro.ThermalBore> bores, LogAxis logAxis,
                     HybridMaterialPolicy.Relief relief) {
            this(mask, organic, anchor, occludes, bores, logAxis, relief, false);
        }
        public Block(long mask,boolean organic,boolean anchor,boolean occludes){this(mask,organic,anchor,occludes,List.of(),LogAxis.NONE);}
        public Block(long mask,boolean organic,boolean anchor,boolean occludes,List<com.terminaldetector.drmd.world.micro.ThermalBore> bores){this(mask,organic,anchor,occludes,bores,LogAxis.NONE);}
        public Block(long mask, boolean organic, boolean anchor, boolean occludes,
                     List<com.terminaldetector.drmd.world.micro.ThermalBore> bores, LogAxis logAxis) {
            this(mask, organic, anchor, occludes, bores, logAxis, HybridMaterialPolicy.Relief.DENSE);
        }
        public Block {
            bores = List.copyOf(bores);
            if (fluid && (mask!=0 || organic || anchor || occludes || rigid || !bores.isEmpty() || logAxis!=LogAxis.NONE))
                throw new IllegalArgumentException("fluid descriptor cannot own solid cells");
            if (rigid) {
                if (organic || !bores.isEmpty()) throw new IllegalArgumentException("projected rigid cell");
                anchor = true;
            }
            java.util.Objects.requireNonNull(logAxis);
            java.util.Objects.requireNonNull(relief);
            if (bores.size() > 2) throw new IllegalArgumentException("thermal shape budget");
        }
        // Each cache lookup hashes 27 descriptors. Air and solid have the
        // same Long.hashCode (0), so combine the two halves without a material branch.
        boolean sculptable() {
            return organic && !anchor && logAxis == LogAxis.NONE && mask != 0
                    && bores.isEmpty() && relief.sculptable();
        }

        // Shape before subtractive edits. Never use this mask for face
        // exposure, support, collision occupancy, drops or material edits.
        boolean hasEnvelope() { return mask == MicroGrid.FULL || sculptable(); }

        @Override public int hashCode() {
            int flags = (organic ? 1 : 0) | (anchor ? 2 : 0) | (occludes ? 4 : 0)
                    | (rigid ? 8 : 0) | (logAxis.ordinal() << 4) | (relief.ordinal() << 6) | (fluid ? 512 : 0);
            int h = ((int)mask * 31 + (int)(mask >>> 32)) * 31 + flags;
            return bores.isEmpty() ? h : h * 31 + bores.hashCode();
        }
        public static final Block AIR = new Block(0, false, false, false);
        public static final Block FLUID = new Block(0,false,false,false,List.of(),LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE,false,true);
    }
    public record Neighbourhood(List<Block> blocks, int reliefSites) {
        public Neighbourhood(List<Block> blocks) { this(blocks, 0); }
        public Neighbourhood {
            if (blocks.size() != 27) throw new IllegalArgumentException("Expected 3x3x3 blocks");
            blocks = List.copyOf(blocks);
        }
        public Block at(int x, int y, int z) { return blocks.get(((y+1)*3+z+1)*3+x+1); }
    }
    public record Point(double x, double y, double z) {
        Point plus(Point b) { return new Point(x+b.x,y+b.y,z+b.z); }
        Point times(double a) { return new Point(x*a,y*a,z*a); }
    }
    public record Vertex(Point position, Point texturePosition, Point normal) {}
    /** Direction order: DOWN, UP, NORTH, SOUTH, WEST, EAST. Outward winding. */
    public record Face(int direction, List<Vertex> vertices) {
        public Face { vertices = List.copyOf(vertices); }
    }
    public record Bounds(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {}
    /** Quarter cell vertices in (dy,dz,dx) order, shared exactly with emitted face triangles. */
    public record Cell(List<Point> vertices) {
        public Cell{vertices=List.copyOf(vertices);if(vertices.size()!=8)throw new IllegalArgumentException("eight cell vertices");}
    }
    private static final Point ZERO = new Point(0,0,0);
    private static final int[][] STEPS = {{0,-1,0},{0,1,0},{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};
    // Original texture lattice is immutable and independent of material, world and damage.
    private static final Point[] LATTICE = lattice();
    private static Point[] lattice() {
        var points = new Point[125];
        for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) for (int x=0;x<=4;x++)
            points[index(x,y,z)] = new Point(x*.25,y*.25,z*.25);
        return points;
    }
    // The cold, authored lattice never moves. Share its immutable vertex attributes
    // across blocks and mesh workers. ZERO selects the per-face normal in the baker.
    private static final Vertex[] RIGID_VERTICES = rigidVertices();
    private static Vertex[] rigidVertices() {
        var result = new Vertex[LATTICE.length];
        for (int i=0; i<result.length; i++) result[i] = new Vertex(LATTICE[i], LATTICE[i], ZERO);
        return result;
    }
    private final Neighbourhood neighbours;
    private final Block self;
    private final boolean thermal, axisAware, mixedAxes, fracture, shoreline, partialFrame;
    private final boolean smoothLighting, panel;
    private Point[] vertices;
    private Point[] cornerOffsets, reliefOffsets;
    private Point[] cornerNormals, junctionNormals, sculptNormals;
    private int ridgeCorners, tunnelCorners, convexTips, concaveTips;
    private Hollow[] hollows;
    private Vertex[] sphere;
    private record Bend(int start, int axis, Point from, Point to, Point normalDelta) {
        double parameter(Point grid) { return axis==1 ? grid.x : axis==4 ? grid.y : grid.z; }
        double weight(Point grid,double t) {
            double u=(start&1)==0?1-grid.x:grid.x;
            double v=(start&4)==0?1-grid.y:grid.y;
            double w=(start&2)==0?1-grid.z:grid.z;
            return t*(1-t)*(axis==1?v*w:axis==4?u*w:u*v);
        }
    }
    private Bend[] bends;
    private int bendCount, slopeBends;

    public HybridMesh(Neighbourhood neighbours) {
        this(neighbours,false);
    }

    /** Only the client requests faceted armour. The authoritative masks,
     * collision cells and the terrain renderer keep their precise lattice. */
    public List<Face> bodyFaces() {
        return self.rigid && self.mask!=MicroGrid.FULL && self.mask!=0
                ? new HybridMesh(neighbours,true).faces() : faces();
    }

    private HybridMesh(Neighbourhood neighbours,boolean panel) {
        this.panel = panel;
        this.neighbours = neighbours;
        self = neighbours.at(0,0,0);
        if (self.rigid) {
            thermal = axisAware = mixedAxes = fracture = shoreline = partialFrame = smoothLighting = false;
            return;
        }
        int logAxes=0;
        boolean hasBore = false, hasCut = false, hasFluid = false, hasFrame=false;
        for (Block block : neighbours.blocks) {
            hasFrame |= halfGridFrame(block);
            hasFluid |= block.fluid;
            hasBore |= !block.bores.isEmpty();
            if (block.logAxis!=LogAxis.NONE) logAxes |= 1 << block.logAxis.ordinal();
            hasCut |= block.mask != 0 && block.mask != MicroGrid.FULL && block.bores.isEmpty();
        }
        partialFrame=self.organic && hasFrame;
        shoreline = self.organic && hasFluid;
        thermal = hasBore;
        axisAware = self.organic && logAxes!=0;
        mixedAxes = Integer.bitCount(logAxes)>1;
        fracture = (self.organic || self.mask != MicroGrid.FULL) && hasCut;
        // A feature anywhere in the 3x3x3 halo must not change the lighting on the
        // opposite edge, where the next block does not have the same halo.
        smoothLighting = self.organic;
    }

    private void prepareCorners() {
        if (cornerOffsets != null) return;
        cornerOffsets = new Point[8];
        if (smoothLighting) cornerNormals = new Point[8];
        for (int y=0;y<2;y++) for (int z=0;z<2;z++) for (int x=0;x<2;x++) {
            int i = (y*2+z)*2+x;
            if (smoothLighting) cornerNormals[i] = ZERO;
            cornerOffsets[i] = self.organic && self.bores.isEmpty() ? cornerOffset(x,y,z) : ZERO;
        }
        if (!smoothLighting) return;
        if (convexTips == 255) {
            sphere = SPHERES[self.relief.ordinal()];
            return;
        }
        for (int i=0;i<8;i++) for (int axis=1;axis<=4;axis<<=1) {
            if ((i & axis) == 0) prepareBend(i, axis);
        }
    }

    /** Blend a level patch into a ledge along the shared lattice edge. Each endpoint
     * projects the edge onto its tangent plane. The same cubic is used by every owner,
     * including across material and section boundaries. No interpolation through cuts,
     * anchors or disconnected tips. A planar slope needs no extra tessellation. */
    private void prepareBend(int start, int axis) {
        int end = start | axis;
        // A spherical cap already bends its incident exposed edges. Applying a
        // second tangent displacement here could turn a small tip inside out.
        int ends = (1 << start) | (1 << end);
        if (((convexTips | concaveTips) & ends) != 0) return;
        Point n = cornerNormals[start], m = cornerNormals[end];
        double nn = squared(n,ZERO), mm = squared(m,ZERO);
        double dot = n.x*m.x+n.y*m.y+n.z*m.z;
        // A one-block rock rib and its dual, a narrow cave or shaft,
        // have no flat endpoints. Keep convex and concave pairs separate
        // so a tunnel opening cannot accidentally join a detached rib.
        if (dot == 0) {
            if ((ridgeCorners & ends) == ends) roundSection(start, axis, n, m, 1);
            else if ((tunnelCorners & ends) == ends) roundSection(start, axis, n, m, -1);
            return;
        }
        if (dot<0) return;
        // A run of successive steps can have no flat corners at all.
        // Opposite convex/concave pairs with the same outward normal form
        // a continuous slope. Its chord depends on the material hardness.
        boolean slope=dot==8 && (ridgeCorners&ends)!=0 && (tunnelCorners&ends)!=0;
        // Also blend sloped faces around a diagonal spur. Only use a tangent
        // where the two normals agree on the outward half-space. A vanishing
        // gradient or a saddle must keep its original edge.
        if (!slope && (n.equals(m) || nn<3 || mm<3)) return;
        Point a = cornerOffsets[start], b = cornerOffsets[end];
        double dx = b.x-a.x+(axis==1?1:0), dy = b.y-a.y+(axis==4?1:0), dz = b.z-a.z+(axis==2?1:0);
        double d0 = -(dx*n.x+dy*n.y+dz*n.z)/nn, d1 = (dx*m.x+dy*m.y+dz*m.z)/mm;
        if (Math.abs(d0)+Math.abs(d1)<1e-10) return;
        if (!slope && nn!=16 && mm!=16) {
            // Bound each endpoint control on a short mixed-material edge.
            // The chord and both gradients are the same for every owner.
            double limit=.55*Math.sqrt(dx*dx+dy*dy+dz*dz);
            d0=Math.clamp(d0,-limit/Math.sqrt(nn),limit/Math.sqrt(nn));
            d1=Math.clamp(d1,-limit/Math.sqrt(mm),limit/Math.sqrt(mm));
        }
        Point from=n.times(d0), to=m.times(d1), normalDelta=ZERO;
        if (slope) {
            // C(t) = A + D*t + from*t*(1-t)*(1-2*t). At both ends
            // T=D+from lies in the shared tangent plane. The normal
            // n + normalDelta*t*(1-t) stays perpendicular to C'(t).
            Point tangent=new Point(dx+from.x,dy+from.y,dz+from.z);
            double length2=squared(tangent,ZERO);
            if (length2<1e-12) return;
            normalDelta=tangent.times(6*nn*d0/length2);
            slopeBends|=1<<bendCount;
        }
        if (bends == null) bends = new Bend[12];
        bends[bendCount++] = new Bend(start,axis,from,to,normalDelta);
    }

    /**
     * The two incident samples must refer to the same pair of blocks at
     * both endpoints. Cavity normals point into air, so invert the radial
     * displacement for their profile while preserving their shading normals.
     * Match a quarter-circle cubic in its cross-section, retaining the original
     * material-dependent endpoints and all positions along the longitudinal axis.
     */
    private void roundSection(int start, int axis, Point n, Point m, int polarity) {
        double from = axis == 1 ? n.x : axis == 4 ? n.y : n.z;
        double to = axis == 1 ? m.x : axis == 4 ? m.y : m.z;
        if (from != -2*polarity || to != 2*polarity) return;
        Point a = cornerOffsets[start], b = cornerOffsets[start | axis];
        double span = 1 + (axis == 1 ? b.x-a.x : axis == 4 ? b.y-a.y : b.z-a.z);
        // The cubic's endpoint derivative is three times its control offset.
        // In these axes each tangent component is 2*tan(pi/8) times the chord.
        double tangent = 2 * (Math.sqrt(2) - 1) * span;
        double turn = tangent - span;
        double radial = polarity * .25 * tangent;
        double x = (n.x + m.x) * radial;
        double y = (n.y + m.y) * radial;
        double z = (n.z + m.z) * radial;
        Point first = new Point(axis == 1 ? turn : x, axis == 4 ? turn : y, axis == 2 ? turn : z);
        Point last = new Point(axis == 1 ? -turn : x, axis == 4 ? -turn : y, axis == 2 ? -turn : z);
        if (bends == null) bends = new Bend[12];
        bends[bendCount++] = new Bend(start,axis,first,last,ZERO);
    }

    private Point curved(Point p, Point grid) {
        double x=p.x,y=p.y,z=p.z;
        for (int i=0;i<bendCount;i++) {
            Bend bend=bends[i];
            double t=bend.parameter(grid);
            double weight=bend.weight(grid,t);
            if (weight==0) continue;
            x+=weight*((1-t)*bend.from.x+t*bend.to.x);
            y+=weight*((1-t)*bend.from.y+t*bend.to.y);
            z+=weight*((1-t)*bend.from.z+t*bend.to.z);
        }
        return new Point(x,y,z);
    }

    // Equal-area-like cube-to-sphere projection. On any outer plane
    // x²+y²+z² after projection is exactly 3. The same 125 points, including
    // interior sites, drive rendering, collision and inverse material picks.
    private static final Point[] CURVE = new Point[LATTICE.length];
    private static final Vertex[][] SPHERES = new Vertex[HybridMaterialPolicy.Relief.values().length][LATTICE.length];
    static {
        for (int i=0; i<LATTICE.length; i++) {
            Point g=LATTICE[i];
            double x=2*g.x-1, y=2*g.y-1, z=2*g.z-1;
            var d = new Point(x*bulge(y*y,z*z),y*bulge(z*z,x*x),z*bulge(x*x,y*y));
            CURVE[i]=d;
            Point v=new Point(x+d.x,y+d.y,z+d.z);
            Point normal=v.times(1/Math.sqrt(3));
            for (var relief:HybridMaterialPolicy.Relief.values()) {
                // Hard rock has a wide shoulder. A free sphere must still fit
                // inside a single block to avoid crossing an empty neighbour.
                double half=Math.min(.5/Math.sqrt(3), .5-.25*relief.smoothing());
                SPHERES[relief.ordinal()][i]=new Vertex(
                        new Point(.5+half*v.x,.5+half*v.y,.5+half*v.z), g,normal);
            }
        }
    }

    private static double bulge(double a,double b) {
        return Math.sqrt(3 - 1.5*(a+b) + a*b) - 1;
    }

    private static double weight(int i, Point g) {
        return ((i&1)==0?1-g.x:g.x)*((i&4)==0?1-g.y:g.y)*((i&2)==0?1-g.z:g.z);
    }

    // Inverse caps use the centre of the *empty* neighbour. The owner's
    // local origin cancels in the subtraction, even across a chunk seam.
    private record Hollow(int x, int y, int z, double half) {
        Point delta(int u,int v,int w) {
            return CURVE[index(Math.clamp(u-x,0,4),Math.clamp(v-y,0,4),Math.clamp(w-z,0,4))];
        }
    }

    private Point caps(Point p, Point grid, int x, int y, int z, boolean normal) {
        double a=p.x,b=p.y,c=p.z;
        if (convexTips!=0) {
            double sum=0;
            for (int bits=convexTips;bits!=0;bits&=bits-1)
                sum+=weight(Integer.numberOfTrailingZeros(bits),grid);
            double w=normal ? sum : sum*(.5-.25*self.relief.smoothing());
            Point delta=CURVE[index(x,y,z)];
            a+=w*delta.x; b+=w*delta.y; c+=w*delta.z;
        }
        for (int bits=concaveTips;bits!=0;bits&=bits-1) {
            int i=Integer.numberOfTrailingZeros(bits);
            double w=weight(i,grid);
            if (w==0) continue;
            Hollow h=hollows[i];
            Point d=h.delta(x,y,z);
            w*=normal ? -1 : h.half;
            a+=w*d.x; b+=w*d.y; c+=w*d.z;
        }
        return new Point(a,b,c);
    }

    private boolean capped() { return (convexTips|concaveTips)!=0; }

    static Point interpolate(Point[] corners, double x, double y, double z) {
        double a = 0, b = 0, c = 0;
        for (int i = 0; i < corners.length; i++) {
            var corner = corners[i];
            if (corner == ZERO) continue;
            double weight = ((i&1)==0?1-x:x) * ((i&4)==0?1-y:y) * ((i&2)==0?1-z:z);
            a += corner.x * weight;
            b += corner.y * weight;
            c += corner.z * weight;
        }
        return new Point(a, b, c);
    }

    boolean unwarpedFullCube() {
        if (self.mask != MicroGrid.FULL || axisAware || thermal || fracture) return false;
        prepareCorners();
        if (bendCount!=0 || capped() || reliefOffsets!=null) return false;
        for (Point offset : cornerOffsets) if (!offset.equals(ZERO)) return false;
        return true;
    }

    private Point smoothNormal(Point tex) {
        if (axisAware || fracture || thermal) {
            Point detail = detailNormal((int)(tex.x * 4), (int)(tex.y * 4), (int)(tex.z * 4));
            if (detail != null) return detail;
        }
        if (!smoothLighting) return ZERO;
        prepareCorners();
        Point gradient = interpolate(cornerNormals, tex.x, tex.y, tex.z);
        if (capped()) gradient=caps(gradient,tex,(int)(tex.x*4),(int)(tex.y*4),(int)(tex.z*4),true);
        if (reliefOffsets!=null) gradient=GroundRelief.normal(reliefOffsets,tex,gradient);
        double x=gradient.x,y=gradient.y,z=gradient.z;
        for (int bits=slopeBends;bits!=0;bits&=bits-1) {
            Bend bend=bends[Integer.numberOfTrailingZeros(bits)];
            double w=bend.weight(tex,bend.parameter(tex));
            if (w==0) continue;
            x+=w*bend.normalDelta.x;
            y+=w*bend.normalDelta.y;
            z+=w*bend.normalDelta.z;
        }
        double length=Math.sqrt(x*x+y*y+z*z);
        if (length<=1e-12) return ZERO;
        double inv=1/length;
        return new Point(x*inv,y*inv,z*inv);
    }

    /** Only the eight cells touching the vertex own its normal. Null means intact terrain.
     * Keep flat bark and engineered trim on the triangle normal, smooth cut walls toward
     * empty cells. Visibility flags are intentionally absent: they differ by material. */
    private Point detailNormal(int x, int y, int z) {
        if (sculptNormals!=null) {
            Point normal=sculptNormals[index(x,y,z)];
            if (normal!=null) return normal;
        }
        boolean damaged = false;
        int gx = 0, gy = 0, gz = 0;
        for (int dy=0; dy<2; dy++) for (int dz=0; dz<2; dz++) for (int dx=0; dx<2; dx++) {
            int qx=x+dx-1, qy=y+dy-1, qz=z+dz-1;
            Block block=neighbours.at(qx >> 2, qy >> 2, qz >> 2);
            if (block.rigid || block.logAxis != LogAxis.NONE || (block.anchor && block.mask == MicroGrid.FULL)) return ZERO;
            damaged |= cutAt(block,qx,qy,qz) || !block.bores.isEmpty();
            if (!MicroGrid.get(block.mask, qx & 3, qy & 3, qz & 3)) continue;
            gx += 1 - 2*dx;
            gy += 1 - 2*dy;
            gz += 1 - 2*dz;
        }
        if (!damaged) return null;
        double length = Math.sqrt(gx*gx + gy*gy + gz*gz);
        return length == 0 ? ZERO : new Point(gx/length, gy/length, gz/length);
    }

    // Each square-to-disk profile (radius 3/8) has just 25 lattice sites.
    // Use local displacements to make the joint independent of its owner.
    private record Bark(double du,double dv,double radialU,double radialV,double weight) {}
    private static final Bark[] BARK = barkProfiles();
    private static Bark[] barkProfiles() {
        var profiles=new Bark[25];
        for (int j=0;j<5;j++) for (int i=0;i<5;i++) {
            double u=i*.25-.5,v=j*.25-.5;
            double a=.75*u*Math.sqrt(1-2*v*v), b=.75*v*Math.sqrt(1-2*u*u);
            double du=a-u,dv=b-v;
            // Weight the nearer cylinder more strongly. The squared inset
            // of the bark (1/8 block) keeps the centreline finite.
            profiles[5*j+i]=new Bark(du,dv,a,b,1/(.125*.125+du*du+dv*dv));
        }
        return profiles;
    }

    /** The same incident log axes choose a shared point on either side of a seam, including
     * perpendicular branches. Only cross-sections contract; a straight trunk keeps its length.
     * Engineered anchors and thermal cells pin their interface; bore projection stays authoritative. */
    private Point logVertex(Point p,int x,int y,int z) {
        boolean pinned=false;
        int profiles=0;
        double sx=0,sy=0,sz=0,nx=0,ny=0,nz=0,total=0;
        LogAxis axis=LogAxis.NONE;
        int ox=0, oy=0, oz=0;
        boolean parallel=true, spanX=false, spanY=false, spanZ=false;
        for(int dy=y==0?-1:0;dy<=(y==4?1:0);dy++)for(int dz=z==0?-1:0;dz<=(z==4?1:0);dz++)for(int dx=x==0?-1:0;dx<=(x==4?1:0);dx++) {
            var block=neighbours.at(dx,dy,dz);
            if (halfGridFrame(block) && !touches(block,x-4*dx,y-4*dy,z-4*dz)) continue;
            pinned|=block.anchor||!block.bores.isEmpty();
            if(block.logAxis==LogAxis.NONE || !touches(block,x-4*dx,y-4*dy,z-4*dz))continue;
            if(axis==LogAxis.NONE) {
                axis=block.logAxis;
                ox=dx; oy=dy; oz=dz;
            }
            parallel &= axis==block.logAxis;
            spanX |= dx!=ox;
            spanY |= dy!=oy;
            spanZ |= dz!=oz;
            // Continue each straight side all the way to the centres of its
            // adjoining logs. Adjusting only the seam leaves a notch one
            // quarter-voxel to either side of the joint.
            if (parallel && !pinned) {
                if (!spanX && axis!=LogAxis.X && x!=2)
                    spanX = joined(block,dx,dy,dz,p.x>dx+.5?1:-1,0,0,x,y,z);
                if (!spanY && axis!=LogAxis.Y && y!=2)
                    spanY = joined(block,dx,dy,dz,0,p.y>dy+.5?1:-1,0,x,y,z);
                if (!spanZ && axis!=LogAxis.Z && z!=2)
                    spanZ = joined(block,dx,dy,dz,0,0,p.z>dz+.5?1:-1,x,y,z);
            }
            if (!mixedAxes || pinned) continue;
            int u=block.logAxis==LogAxis.X ? y-4*dy : x-4*dx;
            int v=block.logAxis==LogAxis.Z ? y-4*dy : z-4*dz;
            // Collinear logs stacked end to end are a single cylinder.
            // Count that profile only once at a T or three-way junction.
            int bit=1 << (4*(block.logAxis.ordinal()-1)+(u>2?1:0)+(v>2?2:0));
            if ((profiles&bit)!=0) continue;
            profiles|=bit;
            Bark bark=BARK[v*5+u];
            double w=bark.weight;
            total+=w;
            if (block.logAxis==LogAxis.X) {
                sy+=w*bark.du; sz+=w*bark.dv;
                ny+=w*bark.radialU; nz+=w*bark.radialV;
            } else if (block.logAxis==LogAxis.Y) {
                sx+=w*bark.du; sz+=w*bark.dv;
                nx+=w*bark.radialU; nz+=w*bark.radialV;
            } else {
                sx+=w*bark.du; sy+=w*bark.dv;
                nx+=w*bark.radialU; ny+=w*bark.radialV;
            }
        }
        if (axis==LogAxis.NONE || pinned) return axis==LogAxis.NONE ? null : p;
        // A hard nearest-cylinder decision switches sides in the middle
        // of an elbow. Blend the surface and its gradient with the same
        // weights, without preferring any world axis on an equal distance.
        if (!parallel) {
            double length=nx*nx+ny*ny+nz*nz;
            if (self.logAxis!=LogAxis.NONE && length>1e-16) {
                if (junctionNormals==null) junctionNormals=new Point[125];
                double inv=1/Math.sqrt(length);
                junctionNormals[index(x,y,z)]=new Point(nx*inv,ny*inv,nz*inv);
            }
            return new Point(p.x+sx/total,p.y+sy/total,p.z+sz/total);
        }
        // Parallel logs in a large trunk share a cross-section. Selecting
        // the nearest individual cylinder biases every joint toward the
        // negative world axis. Preserve the shared plane and contract only
        // the remaining transverse coordinate, like a capsule's straight side.
        if (spanX && axis!=LogAxis.X || spanY && axis!=LogAxis.Y || spanZ && axis!=LogAxis.Z) {
            return new Point(spanX || axis==LogAxis.X ? p.x : ox+.5+.75*(p.x-ox-.5),
                    spanY || axis==LogAxis.Y ? p.y : oy+.5+.75*(p.y-oy-.5),
                    spanZ || axis==LogAxis.Z ? p.z : oz+.5+.75*(p.z-oz-.5));
        }
        // The common straight-trunk path never accumulates joint weights.
        int u=axis==LogAxis.X ? y-4*oy : x-4*ox;
        int v=axis==LogAxis.Z ? y-4*oy : z-4*oz;
        Bark bark=BARK[v*5+u];
        return axis==LogAxis.X ? new Point(p.x,oy+.5+bark.radialU,oz+.5+bark.radialV)
                : axis==LogAxis.Y ? new Point(ox+.5+bark.radialU,p.y,oz+.5+bark.radialV)
                : new Point(ox+.5+bark.radialU,oy+.5+bark.radialV,p.z);
    }

    // Each quarter voxel contributes exactly eight lattice vertices.
    // A cut only changes the bark where its last adjacent voxel disappeared.
    private static final long[] INCIDENT = incidentMasks();
    private static long[] incidentMasks() {
        long[] masks=new long[125];
        for (int y=0;y<4;y++) for (int z=0;z<4;z++) for (int x=0;x<4;x++) {
            long bit=1L<<MicroGrid.index(x,y,z);
            for (int i=0;i<8;i++) masks[index(x+(i&1),y+(i>>2),z+((i>>1)&1))] |= bit;
        }
        return masks;
    }

    private static boolean touches(Block block,int x,int y,int z) {
        return block.mask==MicroGrid.FULL || (block.mask & INCIDENT[index(x,y,z)])!=0;
    }

    private boolean joined(Block source,int dx,int dy,int dz,int sx,int sy,int sz,int x,int y,int z) {
        Block next=neighbours.at(dx+sx,dy+sy,dz+sz);
        if (next.logAxis!=source.logAxis || !next.bores.isEmpty() || next.anchor) return false;
        if (source.mask==MicroGrid.FULL && next.mask==MicroGrid.FULL) return true;
        // Project this sample onto the seam in both local quarter grids.
        int u=sx==0 ? x-4*dx : 2+2*sx;
        int v=sy==0 ? y-4*dy : 2+2*sy;
        int w=sz==0 ? z-4*dz : 2+2*sz;
        return touches(source,u,v,w) && touches(next,u-4*sx,v-4*sy,w-4*sz);
    }

    /** The radial normal is evaluated on the same warped quarter lattice as
     * collision. Flat interfaces and cut surfaces use the geometric normal.
     * At a trunk join the shared coordinate is on the plane, with zero radial
     * contribution, so both owners return the same outward vector. */
    private Point barkNormal(Point grid, Point pos) {
        if (!self.bores.isEmpty() || grid.equals(pos)) return ZERO;
        double x=self.logAxis==LogAxis.X || grid.x==pos.x ? 0 : pos.x-.5;
        double y=self.logAxis==LogAxis.Y || grid.y==pos.y ? 0 : pos.y-.5;
        double z=self.logAxis==LogAxis.Z || grid.z==pos.z ? 0 : pos.z-.5;
        double length=x*x+y*y+z*z;
        // Perpendicular branches can own a vertex on a different cylinder.
        // Only use this log's radial gradient on its actual outer arc.
        if (Math.abs(length-.375*.375)>1e-12) return ZERO;
        return new Point(x/.375,y/.375,z/.375);
    }

    private static double squared(Point a,Point b){double x=a.x-b.x,y=a.y-b.y,z=a.z-b.z;return x*x+y*y+z*z;}
    /** Nonlinear cross-sections need their shared cell bounds, rather than one corner-only box. */
    public boolean axisAware(){
        if (axisAware) return true;
        if (!self.organic || self.mask!=MicroGrid.FULL) return false;
        if (thermal || fracture) return true;
        if (shoreline) return !unwarpedFullCube();
        prepareCorners();
        if (bendCount!=0 || capped() || reliefOffsets!=null) return true;
        // BlockBody would enclose a plain trilinear slope in one box too.
        // The eight corners describe an axis-aligned box only if each
        // coordinate is constant across both of its opposite face planes.
        for (int i=0;i<8;i++) {
            Point p=cornerOffsets[i];
            if (p.x!=cornerOffsets[i&1].x || p.z!=cornerOffsets[i&2].z || p.y!=cornerOffsets[i&4].y)
                return true;
        }
        return false;
    }
    long occupancy() { return self.mask; }

    /** Both sides of a block seam use the same incident cells and union field. Untouched engineered anchors remain sharp. */
    private Point thermalVertex(Point p,int x,int y,int z){
        com.terminaldetector.drmd.world.micro.ThermalBore nearest=null;double signed=Double.POSITIVE_INFINITY;int ox=0,oy=0,oz=0;
        for(int dy=y==0?-1:0;dy<=(y==4?1:0);dy++)for(int dz=z==0?-1:0;dz<=(z==4?1:0);dz++)for(int dx=x==0?-1:0;dx<=(x==4?1:0);dx++){
            var block=neighbours.at(dx,dy,dz);if(block.anchor&&block.bores.isEmpty())return p;
            for(var bore:block.bores){double d=bore.distance(p.x-dx,p.y-dy,p.z-dz)-bore.radius();if(d<signed){signed=d;nearest=bore;ox=dx;oy=dy;oz=dz;}}
        }
        if(nearest==null||Math.abs(signed)>com.terminaldetector.drmd.world.micro.ThermalBore.SHELL)return p;
        var q=nearest.project(p.x-ox,p.y-oy,p.z-oz);return new Point(q.x()+ox,q.y()+oy,q.z()+oz);
    }

    private static boolean cutAt(Block block, int x, int y, int z) {
        if (block.mask == MicroGrid.FULL || block.mask == 0) return false;
        // A remote edit in the same block must leave the untouched skin intact.
        return !block.sculptable() || !MicroGrid.get(block.mask,x&3,y&3,z&3);
    }

    // The 1,3,3,1 binomial kernel straddles the same world quarter cells
    // for all eight possible owners of a vertex. Its first moment gives an
    // outward gradient, and the half-density contour rounds a stair into a
    // slope. It needs only the existing one-block halo, even at XYZ corners.
    private Point sculptOffset(int x,int y,int z, Point localNormal, double response) {
        int density=0, nx=0, ny=0, nz=0;
        for (int dy=-2;dy<=1;dy++) for (int dz=-2;dz<=1;dz++) {
            int qy=y+dy,qz=z+dz;
            int row=(dy==-1 || dy==0 ? 3 : 1)*(dz==-1 || dz==0 ? 3 : 1);
            for (int dx=-2;dx<=1;dx++) {
                int qx=x+dx;
                Block block=neighbours.at(qx>>2,qy>>2,qz>>2);
                if (!MicroGrid.get(block.mask,qx&3,qy&3,qz&3)) continue;
                int w=row*(dx==-1 || dx==0 ? 3 : 1);
                density+=w;
                nx-=w*(2*dx+1);
                ny-=w*(2*dy+1);
                nz-=w*(2*dz+1);
            }
        }
        // A thin web or two disconnected tips can cancel the gradient.
        // Do not bridge separate pieces or rotate their normals backwards.
        if (nx*localNormal.x+ny*localNormal.y+nz*localNormal.z<=0) return ZERO;
        double length=Math.sqrt(nx*nx+ny*ny+nz*nz);
        Point normal=new Point(nx/length,ny/length,nz/length);
        if (sculptNormals==null) sculptNormals=new Point[125];
        sculptNormals[index(x,y,z)]=normal;
        // The sum of all weights is 8^3. On a 45-degree stair the first
        // moment underestimates distance to its bisector, so relax toward
        // that plane. Cap each axis below one movement-raster pitch: even
        // two opposing corners leave the two middle voxels of a bore open.
        double axis=Math.max(Math.abs(nx),Math.max(Math.abs(ny),Math.abs(nz)));
        double limit=Math.min(.34*response,.24*length/axis);
        double distance=Math.clamp(1.375*response*(density-256)/length,-limit,limit);
        return distance==0 ? ZERO : normal.times(distance*MicroGrid.CELL_SIZE);
    }

    /** Only a missing incident cell may move a site on a sculptable surface. */
    private Point cavityOffset(int x,int y,int z) {
        int solid=0;boolean damaged=false,sculpt=true;
        double smoothing = 0;
        for(int dy=0;dy<2;dy++)for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++) {
            int qx=x+dx-1,qy=y+dy-1,qz=z+dz-1;
            var block=neighbours.at(Math.floorDiv(qx,4),Math.floorDiv(qy,4),Math.floorDiv(qz,4));
            if(block.rigid||block.anchor&&block.mask==MicroGrid.FULL||!block.bores.isEmpty()||block.logAxis!=LogAxis.NONE)return ZERO;
            sculpt &= block.sculptable() || block.mask==0 && !block.fluid && !block.anchor;
            damaged |= cutAt(block,qx,qy,qz);
            int index = (dy*2+dz)*2+dx;
            if (MicroGrid.get(block.mask, qx&3, qy&3, qz&3)) {
                solid |= 1 << index;
                smoothing += block.relief.smoothing();
            }
        }
        if(!damaged || solid == 0)return ZERO;
        Corner corner = CORNERS[solid];
        if (corner.divisor == 0) return ZERO;
        if (sculpt) return sculptOffset(x,y,z,corner.normal,smoothing/Integer.bitCount(solid));
        if ((corner.x | corner.y | corner.z) == 0) return ZERO;
        double scale=.1875 * MicroGrid.CELL_SIZE * smoothing / corner.divisor;
        return new Point(corner.x*scale,corner.y*scale,corner.z*scale);
    }

    // Topology is independent of material. Compute the edge crossings and
    // raw normal once per possible 2x2x2 occupancy. Keep the live sum of
    // hardness weights in its original order so shared edges stay bit-exact.
    private record Corner(Point normal, int x, int y, int z, int divisor, double scale) {}
    private static final Corner[] CORNERS = cornerTable();
    private static Corner[] cornerTable() {
        var result = new Corner[256];
        for (int i=0; i<256; i++) result[i] = topology(i);
        return result;
    }
    private static Corner topology(int solid) {
        int occupiedBlocks = Integer.bitCount(solid);
        int gx=0, gy=0, gz=0;
        for (int i=0; i<8; i++) {
            if ((solid & (1 << i)) == 0) continue;
            gx += (i & 1) == 0 ? 1 : -1;
            gy += (i & 4) == 0 ? 1 : -1;
            gz += (i & 2) == 0 ? 1 : -1;
        }
        int a = 0, b = 0, c = 0, count = 0;
        for (int dy=0;dy<2;dy++) for (int dz=0;dz<2;dz++) for (int dx=0;dx<2;dx++) {
            int i = (dy*2+dz)*2+dx;
            int bit = (solid>>i)&1;
            if (dx==0 && bit != ((solid>>(i+1))&1)) { b += 2*dy-1; c += 2*dz-1; count++; }
            if (dy==0 && bit != ((solid>>(i+4))&1)) { a += 2*dx-1; c += 2*dz-1; count++; }
            if (dz==0 && bit != ((solid>>(i+2))&1)) { a += 2*dx-1; b += 2*dy-1; count++; }
        }
        // A continuous ledge has two occupied (or two missing) samples sharing an edge.
        // Widen its transition while preserving isolated tips and diagonal contacts.
        int pair = occupiedBlocks == 2 ? solid : occupiedBlocks == 6 ? solid ^ 255 : 0;
        int first = Integer.numberOfTrailingZeros(pair);
        int last = 31 - Integer.numberOfLeadingZeros(pair);
        boolean ledge = pair != 0 && Integer.bitCount(first ^ last) == 1;
        return new Corner(new Point(gx,gy,gz), a, b, c, occupiedBlocks * count, ledge ? .5 : .375);
    }

    /** Same eight world blocks choose the offset on either side of any section boundary. */
    private Point cornerOffset(int x, int y, int z) {
        int solid = 0;
        boolean natural = true, dry=true, sculptable=neighbours.reliefSites!=0;
        double depth = 0;
        double smoothing = 0;
        for (int dy=0;dy<2;dy++) for (int dz=0;dz<2;dz++) for (int dx=0;dx<2;dx++) {
            Block block = neighbours.at(x+dx-1,y+dy-1,z+dz-1);
            // The unoccupied half above a slab must not flatten the bank.
            if (halfGridFrame(block) && !touches(block,4-4*dx,4-4*dy,4-4*dz)) continue;
            // prepareCorners initialises normals to ZERO before this call.
            if (block.anchor || !block.bores.isEmpty()
                    || (block.mask != 0 && !block.hasEnvelope())) return ZERO;
            if (block.mask == 0) {
                dry &= !block.fluid;
                continue;
            }
            natural &= block.organic && block.logAxis == LogAxis.NONE;
            sculptable &= block.sculptable();
            depth += block.relief.depth();
            smoothing += block.relief.smoothing();
            solid |= 1 << ((dy*2+dz)*2+dx);
        }
        Corner corner = CORNERS[solid];
        int site = (y*2+z)*2+x;
        if (smoothLighting) cornerNormals[site] = corner.normal;
        // Only a face-adjacent pair has squared gradient eight among
        // two occupied samples (rib) or two empty samples (tunnel).
        if (natural && squared(corner.normal, ZERO)==8) {
            if (Integer.bitCount(solid)==2) ridgeCorners |= 1 << site;
            else if (Integer.bitCount(solid)==6) tunnelCorners |= 1 << site;
        }
        // Four solid quadrants opposite four dry ones constitute a flat
        // interface on any of the six axes. All owners agree on the normal,
        // material blend and the depth sample at this *world* lattice point.
        int sample = neighbours.reliefSites >>> (site*2) & 3;
        if (sculptable && dry && sample!=0 && squared(corner.normal,ZERO)==16) {
            if (reliefOffsets==null) {
                reliefOffsets=new Point[8];
                java.util.Arrays.fill(reliefOffsets,ZERO);
            }
            // The gradient length and the number of materials are both four.
            reliefOffsets[site]=corner.normal.times(-depth*sample/(4*4*3));
        }
        if (natural && dry && self.hasEnvelope()) {
            int count=Integer.bitCount(solid);
            if (count==1) convexTips |= 1 << site;
            if (count==7) {
                int air=Integer.numberOfTrailingZeros(255^solid);
                if (hollows==null) hollows=new Hollow[8];
                hollows[site]=new Hollow(4*(x+(air&1)-1), 4*(y+(air>>2)-1),
                        4*(z+((air>>1)&1)-1),.5-.25*smoothing/7);
                concaveTips |= 1 << site;
            }
        }
        if (corner.divisor == 0) return ZERO;
        double weight = corner.scale * smoothing / corner.divisor;
        return new Point(corner.x*weight, corner.y*weight, corner.z*weight);
    }
    private static int index(int x,int y,int z) { return (y*5+z)*5+x; }

    private static boolean bank(Block b) {
        return b.organic && b.hasEnvelope() && b.bores.isEmpty()
                && b.logAxis==LogAxis.NONE && b.relief!=HybridMaterialPolicy.Relief.CANOPY;
    }

    /** Native water ends at the block plane. A curved bank can retreat from
     * that plane and open an air slit. Correct only the retreating component,
     * leaving both tangent coordinates free. All owners of a seam inspect
     * the same incident fluid/terrain face pairs, including at section edges. */
    private Point shore(Point p, Point grid, int x,int y,int z) {
        int sx=x==0?-1:x==4?1:0, sy=y==0?-1:y==4?1:0, sz=z==0?-1:z==4?1:0;
        if ((sx|sy|sz)==0) return p;
        double a=p.x,b=p.y,c=p.z;
        for (int dy=Math.min(0,sy);dy<=Math.max(0,sy);dy++)
            for (int dz=Math.min(0,sz);dz<=Math.max(0,sz);dz++)
                for (int dx=Math.min(0,sx);dx<=Math.max(0,sx);dx++) {
                    if (!neighbours.at(dx,dy,dz).fluid) continue;
                    if ((a-grid.x)*(2*dx-sx)<0 && bank(neighbours.at(sx-dx,dy,dz))) a=grid.x;
                    if ((b-grid.y)*(2*dy-sy)<0 && bank(neighbours.at(dx,sy-dy,dz))) b=grid.y;
                    if ((c-grid.z)*(2*dz-sz)<0 && bank(neighbours.at(dx,dy,sz-dz))) c=grid.z;
                }
        return a==p.x && b==p.y && c==p.z ? p : new Point(a,b,c);
    }

    // A quarter-thick cut needs its existing rigid rim. Only a complete
    // 2x2x2 group of quarters per octant leaves room for a curved transition.
    private static boolean halfGridFrame(Block block) {
        if (!block.rigid || block.mask==0 || block.mask==MicroGrid.FULL) return false;
        long m=block.mask;
        return ((m ^ (m>>>1)) & 0x5555555555555555L)==0
                && ((m ^ (m>>>4)) & 0x0f0f0f0f0f0f0f0fL)==0
                && ((m ^ (m>>>16)) & 0x0000ffff0000ffffL)==0;
    }

    /** A step can own a mid-face vertex without owning all four corners. */
    private boolean frameContact(int x,int y,int z) {
        for (int dy=y==0?-1:0;dy<=(y==4?1:0);dy++)
            for (int dz=z==0?-1:0;dz<=(z==4?1:0);dz++)
                for (int dx=x==0?-1:0;dx<=(x==4?1:0);dx++) {
                    Block block=neighbours.at(dx,dy,dz);
                    if (block.rigid && touches(block,x-4*dx,y-4*dy,z-4*dz)) return true;
                }
        return false;
    }

    public Point vertex(int x,int y,int z) {
        if (self.rigid && !panel) return LATTICE[index(x,y,z)];
        if (vertices == null) vertices = new Point[125];
        int index = index(x,y,z);
        Point point = vertices[index];
        if (point != null) return point;
        if (panel) return vertices[index]=PanelContour.project(neighbours,LATTICE[index],x,y,z);
        prepareCorners();
        if (partialFrame && frameContact(x,y,z)) return vertices[index]=LATTICE[index];
        if (sphere!=null) {
            Point base = sphere[index].position;
            if (self.mask == MicroGrid.FULL) return base;
            Point cut = cavityOffset(x,y,z);
            // Relax inside the original material coordinates, then project.
            // Applying the offset after projection can invert thin polar cells.
            if (cut==ZERO) return vertices[index]=base;
            Point g = LATTICE[index].plus(cut);
            double a=2*g.x-1, b=2*g.y-1, c=2*g.z-1;
            double half=Math.min(.5/Math.sqrt(3), .5-.25*self.relief.smoothing());
            return vertices[index]=new Point(.5+half*a*(1+bulge(b*b,c*c)),
                    .5+half*b*(1+bulge(c*c,a*a)), .5+half*c*(1+bulge(a*a,b*b)));
        }
        var grid = LATTICE[index];
        point = grid.plus(interpolate(cornerOffsets,grid.x,grid.y,grid.z));
        if (bendCount != 0) point = curved(point,grid);
        if (capped()) point=caps(point,grid,x,y,z,false);
        if (reliefOffsets!=null) point=point.plus(GroundRelief.offset(reliefOffsets,grid));
        var rounded = axisAware ? logVertex(grid,x,y,z) : null;
        if (rounded != null) point = rounded;
        else if (fracture) point = point.plus(cavityOffset(x,y,z));
        if (shoreline && rounded==null && !point.equals(grid)) point=shore(point,grid,x,y,z);
        if (thermal) point = thermalVertex(point,x,y,z);
        return vertices[index] = point;
    }

    public List<Face> faces() {
        if (self.mask == 0) return List.of();
        if (self.mask == MicroGrid.FULL) {
            boolean buried = true;
            for (int[] step : STEPS) {
                Block side = neighbours.at(step[0], step[1], step[2]);
                if (side.mask != MicroGrid.FULL || !side.occludes) { buried = false; break; }
            }
            if (buried) return List.of();
        }
        if (!self.rigid) prepareCorners();
        // A flat seabed still has one surface quad. Only a displaced bank
        // needs the nonlinear merge test for its intermediate water contacts.
        boolean featureAware=panel||axisAware||thermal||fracture||bendCount!=0||capped()||reliefOffsets!=null
                || shoreline && !unwarpedFullCube();
        List<Face> out=new ArrayList<>();
        Vertex[] shared=null;
        for (int d=0;d<6;d++) {
            var side=neighbours.at(STEPS[d][0],STEPS[d][1],STEPS[d][2]);
            long exposed=QuarterFaces.exposed(self.mask,side.occludes?side.mask:0,d);
            if (exposed==0) continue;
            // A complete cell only contributes its outermost slice.
            int start=self.mask==MicroGrid.FULL && (d&1)!=0 ? 3 : 0;
            int end=self.mask==MicroGrid.FULL ? start+1 : 4;
            for (int slice=start;slice<end;slice++) {
                int plane=slice+(d&1);
                int visible=QuarterFaces.slice(exposed,d,slice);
                if (visible==0) continue;
                if (self.rigid && !panel) {
                    while (visible!=0) {
                        int first=Integer.numberOfTrailingZeros(visible);
                        int rect=QuarterFaces.rectangle(visible);
                        int width=Integer.bitCount((rect>>>first)&15);
                        int height=(31-Integer.numberOfLeadingZeros(rect)-first)/4+1;
                        out.add(face(d,plane,first&3,first>>2,width,height,null));
                        visible ^= rect;
                    }
                    continue;
                }
                // A spherical patch has no straight edges to collapse.
                boolean merge = sphere==null && (featureAware || !self.organic || planar(d,slice));
                if (visible==0xffff && merge && !featureAware) {
                    out.add(face(d,plane,0,0,4,4,null));
                    continue;
                }
                if (shared==null && sphere==null) shared=new Vertex[125];
                while (visible!=0) {
                    int first=Integer.numberOfTrailingZeros(visible);
                    int u=first&3,v=first>>2,width=1,height=1;
                    // Thermal projection is nonlinear even on engineered material: never replace its
                    // actual rim/crease with a large quad whose interior skips the shared vertices.
                    if (merge) {
                        while (u+width<4 && (visible & (1 << (first+width)))!=0
                            &&(!featureAware||mergePatch(d,plane,u,v,width+1,height))) width++;
                        outer: while (v+height<4) {
                            for (int i=0;i<width;i++) if ((visible & (1 << (first+height*4+i)))==0) break outer;
                            if(featureAware&&!mergePatch(d,plane,u,v,width,height+1))break;
                            height++;
                        }
                    }
                    for (int j=0;j<height;j++) visible &= ~(((1 << width)-1) << (first+j*4));
                    out.add(face(d,plane,u,v,width,height,shared));
                }
            }
        }
        return List.copyOf(out);
    }

    /** Every incident patch has the same texture coordinate, position and gradient at
     * a lattice site. Keep per-triangle fallback normals in the renderer, not here. */
    private Vertex faceVertex(int d,int plane,int u,int v,Vertex[] shared) {
        int x=d<4?u:plane, y=d<2?plane:v, z=d<2?v:d<4?plane:u;
        int key=index(x,y,z);
        if (self.rigid && !panel) return RIGID_VERTICES[key];
        if (sphere!=null) {
            if (self.mask==MicroGrid.FULL) return sphere[key];
            Point position=vertex(x,y,z);
            Point cutNormal=detailNormal(x,y,z);
            if (cutNormal==null) return sphere[key];
            return new Vertex(position,LATTICE[key],cutNormal);
        }
        Point tex=LATTICE[key];
        // End grain and exposed cuts share positions with bark but have
        // sharp shading rims. Do not cache their normals on the outer arc.
        if (self.logAxis!=LogAxis.NONE && (plane>0 && plane<4
                || self.logAxis==(d<2?LogAxis.Y:d<4?LogAxis.Z:LogAxis.X)))
            return new Vertex(vertex(x,y,z),tex,ZERO);
        if (shared!=null && shared[key]!=null) return shared[key];
        Point position=vertex(x,y,z);
        if (panel) return shared[key]=new Vertex(position,tex,ZERO);
        Point normal=junctionNormals==null ? null : junctionNormals[key];
        if (normal==null) normal=self.logAxis==LogAxis.NONE?smoothNormal(tex):barkNormal(tex,position);
        Vertex vertex=new Vertex(position,tex,normal);
        if (shared!=null) shared[key]=vertex;
        return vertex;
    }

    private Face face(int d,int plane,int u,int v,int width,int height,Vertex[] shared) {
        var a=faceVertex(d,plane,u,v,shared);
        var b=faceVertex(d,plane,u+width,v,shared);
        var c=faceVertex(d,plane,u,v+height,shared);
        var e=faceVertex(d,plane,u+width,v+height,shared);
        List<Vertex> corners=switch(d) {
            case 1 -> List.of(a,c,e,b);
            case 2,5 -> List.of(e,b,a,c);
            default -> List.of(c,a,b,e);
        };
        if (panel) {
            // Cross the diagonals once at bake time. This gives the area-weighted
            // normal of both triangles even on a slightly twisted quarter quad.
            var p=corners.get(0).position;
            var q=corners.get(1).position;
            var r=corners.get(2).position;
            var s=corners.get(3).position;
            double ax=r.x-p.x, ay=r.y-p.y, az=r.z-p.z;
            double bx=s.x-q.x, by=s.y-q.y, bz=s.z-q.z;
            double nx=ay*bz-az*by, ny=az*bx-ax*bz, nz=ax*by-ay*bx;
            double length=Math.sqrt(nx*nx+ny*ny+nz*nz);
            if (length>1e-10) {
                var n=new Point(nx/length,ny/length,nz/length);
                corners=List.of(facet(corners.get(0),n),facet(corners.get(1),n),
                        facet(corners.get(2),n),facet(corners.get(3),n));
            }
        }
        return new Face(d,corners);
    }

    private static Vertex facet(Vertex v,Point normal) {
        return new Vertex(v.position,v.texturePosition,normal);
    }

    /** Merge only a genuinely planar patch whose intermediate points lie on the same quad.
     * Coplanarity alone would replace a round end-cap boundary with its inscribed square. */
    private boolean mergePatch(int d,int plane,int u,int v,int width,int height) {
        // The central samples of a symmetric cubic are collinear, yet its
        // midpoint has a distinct tangent. Keep that light sample on both
        // owners of the strip and still merge along the straight dimension.
        if (reliefOffsets!=null) {
            // An eased curve has collinear samples at 1/4, 1/2 and 3/4.
            // Dropping its midpoint removes the steepest lighting normal.
            int span = (u < 2 && u+width > 2 ? (d<4 ? 1 : 2) : 0)
                    | (v < 2 && v+height > 2 ? (d<2 ? 2 : 4) : 0);
            for (int axis=1; axis<=4; axis<<=1) if ((span & axis)!=0) {
                for (int i=0;i<8;i++) if ((i&axis)==0 &&
                        !reliefOffsets[i].equals(reliefOffsets[i|axis])) return false;
            }
        }
        if (slopeBends!=0) {
            int cuts=(u<2 && u+width>2 ? (d<4?1:2) : 0) | (v<2 && v+height>2 ? (d<2?2:4) : 0);
            int normalAxis=d<2?4:d<4?2:1;
            for (int bits=cuts==0?0:slopeBends;bits!=0;bits&=bits-1) {
                Bend bend=bends[Integer.numberOfTrailingZeros(bits)];
                if ((bend.axis&cuts)!=0 && ((bend.start&normalAxis)==0 ? plane<4 : plane>0)) return false;
            }
        }
        Point a=facePoint(d,plane,u,v),b=facePoint(d,plane,u+width,v),c=facePoint(d,plane,u,v+height),e=facePoint(d,plane,u+width,v+height);
        double ux=b.x-a.x,uy=b.y-a.y,uz=b.z-a.z,vx=c.x-a.x,vy=c.y-a.y,vz=c.z-a.z;
        double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
        if(nx*nx+ny*ny+nz*nz<1e-16||Math.abs(nx*(e.x-a.x)+ny*(e.y-a.y)+nz*(e.z-a.z))>1e-10)return false;
        for(int j=0;j<=height;j++)for(int i=0;i<=width;i++) {
            if ((i==0 || i==width) && (j==0 || j==height)) continue;
            double s=(double)i/width,t=(double)j/height;
            Point p=facePoint(d,plane,u+i,v+j);
            double wa=(1-s)*(1-t),wb=s*(1-t),wc=(1-s)*t,we=s*t;
            double dx=a.x*wa+b.x*wb+c.x*wc+e.x*we-p.x;
            double dy=a.y*wa+b.y*wb+c.y*wc+e.y*we-p.y;
            double dz=a.z*wa+b.z*wb+c.z*wc+e.z*we-p.z;
            if(dx*dx+dy*dy+dz*dz>1e-20)return false;
        }
        return true;
    }

    /** Flat slopes and intact ground need one quad, not sixteen identical planar patches. */
    private boolean planar(int direction,int slice) {
        int plane=slice+(direction%2==1?1:0);
        Point a=facePoint(direction,plane,0,0),b=facePoint(direction,plane,4,0),c=facePoint(direction,plane,0,4);
        double ux=b.x-a.x,uy=b.y-a.y,uz=b.z-a.z,vx=c.x-a.x,vy=c.y-a.y,vz=c.z-a.z;
        double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
        if(nx*nx+ny*ny+nz*nz<1e-16)return false;
        // Only called for an unmodified trilinear field. Its restriction to this slice
        // is bilinear, so every interior point lies in the span of its four corners.
        // Nonlinear bends, bores, logs and fractures still use mergePatch above.
        Point p=facePoint(direction,plane,4,4);
        return Math.abs(nx*(p.x-a.x)+ny*(p.y-a.y)+nz*(p.z-a.z))<=1e-10;
    }
    private Point facePoint(int d,int plane,int u,int v) {
        return d<2?vertex(u,plane,v):d<4?vertex(u,v,plane):vertex(plane,v,u);
    }

    /** Retain the actual warped volume instead of making each curved quarter cell an enclosing box. */
    public List<Cell> collisionCells() {
        var out=new ArrayList<Cell>();
        for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++)if(MicroGrid.get(self.mask,x,y,z)) {
            var points=new ArrayList<Point>(8);
            for(int dy=0;dy<2;dy++)for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++)points.add(vertex(x+dx,y+dy,z+dz));
            out.add(new Cell(points));
        }
        return List.copyOf(out);
    }

    /** Conservative cell AABBs of the same warped volume; not exact triangle collision. */
    public List<Bounds> collisionBounds() {
        List<Bounds> out=new ArrayList<>(Long.bitCount(self.mask));
        for (int y=0;y<4;y++) for (int z=0;z<4;z++) for (int x=0;x<4;x++) if (MicroGrid.get(self.mask,x,y,z)) {
            double minX=2,minY=2,minZ=2,maxX=-1,maxY=-1,maxZ=-1;
            for (int dy=0;dy<2;dy++) for (int dz=0;dz<2;dz++) for (int dx=0;dx<2;dx++) {
                Point p=vertex(x+dx,y+dy,z+dz);
                minX=Math.min(minX,p.x); minY=Math.min(minY,p.y); minZ=Math.min(minZ,p.z);
                maxX=Math.max(maxX,p.x); maxY=Math.max(maxY,p.y); maxZ=Math.max(maxZ,p.z);
            }
            if (maxX>minX && maxY>minY && maxZ>minZ) out.add(new Bounds(minX,minY,minZ,maxX,maxY,maxZ));
        }
        // Only an intact 4x4x4 lattice has this indexing. Keep every
        // surviving cell of a cut individually addressable.
        if (out.size()==64) {
            mergeStrips(out,1);
            mergeStrips(out,4);
            mergeStrips(out,16);
            out.removeIf(java.util.Objects::isNull);
        }
        return List.copyOf(out);
    }

    /** Preserve the exact union of the conservative boxes. A slope extruded
     * across one axis needs at most sixteen strips on the moving-body BVH. */
    private static void mergeStrips(List<Bounds> boxes, int stride) {
        for (int base=0;base<64;base++) {
            if ((base & (3*stride))!=0) continue;
            int head=base;
            for (int i=base+stride;i<=base+3*stride;i+=stride) {
                Bounds a=boxes.get(head), b=boxes.get(i);
                if (a==null || b==null) {head=i; continue;}
                boolean x=a.minX==b.minX && a.maxX==b.maxX;
                boolean y=a.minY==b.minY && a.maxY==b.maxY;
                boolean z=a.minZ==b.minZ && a.maxZ==b.maxZ;
                boolean join=switch(stride) {
                    case 1 -> y && z && b.minX<=a.maxX && a.minX<=b.maxX;
                    case 4 -> y && x && b.minZ<=a.maxZ && a.minZ<=b.maxZ;
                    default -> x && z && b.minY<=a.maxY && a.minY<=b.maxY;
                };
                if (!join) {head=i; continue;}
                boxes.set(head,new Bounds(Math.min(a.minX,b.minX),Math.min(a.minY,b.minY),Math.min(a.minZ,b.minZ),
                        Math.max(a.maxX,b.maxX),Math.max(a.maxY,b.maxY),Math.max(a.maxZ,b.maxZ)));
                boxes.set(i,null);
            }
        }
    }
}
