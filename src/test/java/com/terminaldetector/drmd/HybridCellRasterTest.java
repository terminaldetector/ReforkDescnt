package com.terminaldetector.drmd;
import com.terminaldetector.drmd.world.geometry.*;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HybridCellRasterTest {
    @Test void neighbourEditShiftsCollisionsWithoutChangingCentralOccupancy() {
        var ground = new HybridMesh.Block(-1, true, false, true);
        var around = new ArrayList<>(Collections.nCopies(27, ground));
        for (int i=18; i<27; i++) around.set(i, HybridMesh.Block.AIR);
        var original = new HybridMesh(new HybridMesh.Neighbourhood(around));
        var expected = HybridCellRaster.raster(original.collisionCells());
        HybridCellRaster.raster(original).clear();
        assertEquals(expected, HybridCellRaster.raster(original));
        // The central occupancy is unchanged. Removing a neighbour still
        // shifts the shared vertices and changes the collision silhouette.
        around.set(12, HybridMesh.Block.AIR);
        var edited = new HybridMesh(new HybridMesh.Neighbourhood(around));
        var changed = HybridCellRaster.raster(edited.collisionCells());
        assertNotEquals(expected, changed);
        assertEquals(changed, HybridCellRaster.raster(edited));
        assertEquals(expected, HybridCellRaster.raster(original));
    }

    @Test void streamedCellsMatchMaterializedCellsIncludingTopBitAndQuarterCuts() {
        for (long mask : new long[]{0, Long.MIN_VALUE, -1L, 0x81ffddee5533ff91L}) {
            var blocks = new ArrayList<>(Collections.nCopies(27,HybridMesh.Block.AIR));
            blocks.set(13,new HybridMesh.Block(mask,true,false,true));
            blocks.set(12,new HybridMesh.Block(-1L,true,false,true));
            var mesh=new HybridMesh(new HybridMesh.Neighbourhood(blocks));
            assertEquals(HybridCellRaster.raster(mesh.collisionCells()), HybridCellRaster.raster(mesh));
        }
    }

    private static HybridMesh.Cell shear(double shift){
        var p=new ArrayList<HybridMesh.Point>();
        for(int y=0;y<2;y++)for(int z=0;z<2;z++)for(int x=0;x<2;x++)p.add(new HybridMesh.Point(shift+(x+y)*.25,y*.25,z*.25));
        return new HybridMesh.Cell(p);
    }
    @Test void unchangedEngineeredCubeKeepsExactlyItsExistingSixteenthVolume(){
        var blocks=new ArrayList<HybridMesh.Block>(Collections.nCopies(27,HybridMesh.Block.AIR));blocks.set(13,new HybridMesh.Block(MicroGrid.FULL,false,true,true));
        var mesh=new HybridMesh(new HybridMesh.Neighbourhood(blocks));var bits=HybridCellRaster.raster(mesh.collisionCells());assertEquals(4096,bits.cardinality());
        for(int y=0;y<32;y++)for(int z=0;z<32;z++)for(int x=0;x<32;x++)assertEquals(x>=8&&x<24&&y>=8&&y<24&&z>=8&&z<24,bits.get(HybridCellRaster.index(x,y,z)));
    }
    @Test void trueDiagonalClearanceIsNotFilledByTheOldEnclosingQuarterCellBox(){
        var bits=HybridCellRaster.raster(List.of(shear(0)));int expected=0;
        for(int y=0;y<32;y++)for(int z=0;z<32;z++)for(int x=0;x<32;x++){
            double x0=-.5+x/16d,x1=x0+1d/16,y0=-.5+y/16d,y1=y0+1d/16,z0=-.5+z/16d,z1=z0+1d/16;
            // Independent analytic convex strip x in[y,y+1/4], y/z in[0,1/4].
            boolean intersects=y1>0&&y0<.25&&z1>0&&z0<.25&&x1>Math.max(0,y0)&&x0<Math.min(.25,y1)+.25;
            if(intersects)expected++;assertEquals(intersects,bits.get(HybridCellRaster.index(x,y,z)),"voxel "+x+","+y+","+z);
        }
        assertEquals(expected,bits.cardinality());assertTrue(bits.cardinality()<128,"old AABB filled128 voxels");
        assertFalse(bits.get(HybridCellRaster.index(15,8,8)),"visible outside corner stays traversable");
    }
    @Test void dualShearMatchesTheAnalyticOpenVolumeOnAllThreeAxes() {
        // Two independent gradients, including equal/tangent boundaries. The
        // overlap of each column with the solid is obtained from its two
        // extreme corners, without triangulation or separating axes.
        for(int axis=0;axis<3;axis++) for(int i=-2;i<=2;i++) for(int j=-2;j<=2;j++) {
            double a=i*.5, b=j*.5;
            var points=new ArrayList<HybridMesh.Point>();
            for(int y=0;y<2;y++) for(int z=0;z<2;z++) for(int x=0;x<2;x++) {
                double[] p={x*.25,y*.25,z*.25};
                p[axis]+=.5+a*p[(axis+1)%3]+b*p[(axis+2)%3];
                points.add(new HybridMesh.Point(p[0],p[1],p[2]));
            }
            var expected=new BitSet();
            for(int u=0;u<4;u++) for(int v=0;v<4;v++) {
                double base=16+a*u+b*v;
                double lo=base+Math.min(0,a)+Math.min(0,b);
                double hi=base+Math.max(0,a)+Math.max(0,b)+4;
                int[] pos=new int[3];
                pos[(axis+1)%3]=u+8;
                pos[(axis+2)%3]=v+8;
                for(int w=0;w<32;w++) if(w+1>lo && w<hi) {
                    pos[axis]=w;
                    expected.set(HybridCellRaster.index(pos[0],pos[1],pos[2]));
                }
            }
            assertEquals(expected, HybridCellRaster.raster(List.of(new HybridMesh.Cell(points))),
                    "axis="+axis+" a="+a+" b="+b);
        }
    }

    @Test void identicalCellGeometryTranslatedOneBlockRetainsTheSameRaster(){
        var left=HybridCellRaster.raster(List.of(shear(0)));var right=HybridCellRaster.raster(List.of(shear(1)));
        assertEquals(left.cardinality(),right.cardinality());
        for(int y=0;y<32;y++)for(int z=0;z<32;z++)for(int x=0;x<16;x++)assertEquals(left.get(HybridCellRaster.index(x,y,z)),right.get(HybridCellRaster.index(x+16,y,z)));
    }
    @Test void invalidOrUnboundedCellSourcesNeverAllocateAWorldSizedCollider(){
        assertTrue(HybridCellRaster.raster(List.of()).isEmpty());assertThrows(IllegalArgumentException.class,()->HybridCellRaster.raster(Collections.nCopies(65,shear(0))));
        assertThrows(IllegalArgumentException.class,()->HybridCellRaster.raster(List.of(shear(2))));
        assertThrows(IllegalArgumentException.class,()->new HybridMesh.Cell(List.of()));
    }

    @Test void warpedCellsHaveTheSameUnionInAnyOrderEvenAtDomainEdges(){
        var expected=HybridCellRaster.raster(List.of(shear(-.5)));
        expected.or(HybridCellRaster.raster(List.of(shear(-.375))));
        expected.or(HybridCellRaster.raster(List.of(shear(1))));
        var mixed=List.of(shear(1),shear(-.375),shear(-.5),shear(-.375));
        assertEquals(expected,HybridCellRaster.raster(mixed));
        assertEquals(expected,HybridCellRaster.raster(mixed.reversed()));
    }
    @Test void repeatedProjectionStoragePreservesTheOriginalSixteenthGrid(){
        var random=new Random(11435);
        var ground=new HybridMesh.Block(-1,true,false,true);
        var hard=new HybridMesh.Block(-1,false,true,true);
        for(int i=0;i<32;i++){
            var around=new ArrayList<HybridMesh.Block>();
            for(int n=0;n<27;n++)around.add(switch(random.nextInt(5)){
                case 0,1 -> HybridMesh.Block.AIR;
                case 2 -> hard;
                default -> ground;
            });
            around.set(13,i%2==0?ground:new HybridMesh.Block(random.nextLong(),true,false,true));
            var mesh=new HybridMesh(new HybridMesh.Neighbourhood(around));
            var cells=mesh.collisionCells();
            assertEquals(Long.bitCount(around.get(13).mask()),cells.size());
            var expected=voxelReference(cells);
            double top = expected.isEmpty() ? 0 : -.5 + ((expected.length()-1)/1024 + 1)/16.0;
            assertEquals(top, HybridCellRaster.pathHeight(mesh), "path surface "+i);
            assertGrid(i,"materialized",expected,HybridCellRaster.raster(cells));
            assertGrid(i,"streamed",expected,HybridCellRaster.raster(mesh));
            assertGrid(i,"reverse",expected,HybridCellRaster.raster(cells.reversed()));
            // Sol 68 (22ac776) curved seven of these intact neighbourhoods.
            // Check both sides of the change: an outward shoulder and a clearance.
            if(i==18)assertTrue(expected.get(HybridCellRaster.index(7,8,5)));
            if(i==22)assertFalse(expected.get(HybridCellRaster.index(23,6,20)));
        }
    }

    private static void assertGrid(int sample,String path,BitSet expected,BitSet actual) {
        if(expected.equals(actual))return;
        var diff=(BitSet)expected.clone();
        diff.xor(actual);
        int first=diff.nextSetBit(0);
        fail("sample "+sample+" "+path+" differs at "+diff.cardinality()+" sites, first ("
                +first%32+","+first/1024+","+first/32%32+") expected occupied="+expected.get(first));
    }

    // Forge 4's independent voxel-first traversal (586fd2a) on the actual
    // mesh. No projection scratch buffer, row clipping or aligned fast path.
    // A hash of the old terrain would also fail when the mesh itself changes.
    private static final int[][] SIDES={{2,0,1,3},{4,6,7,5},{5,1,0,4},{6,2,3,7},{4,0,2,6},{7,3,1,5}};
    private static final Point[] AXES={new Point(1,0,0),new Point(0,1,0),new Point(0,0,1)};

    private static BitSet voxelReference(List<HybridMesh.Cell> cells) {
        var occupied=new BitSet(32*32*32);
        for(var cell:cells) {
            var p=cell.vertices();
            double x=0,y=0,z=0;
            var lo=new int[]{32,32,32};
            var hi=new int[3];
            for(var v:p) {
                x+=v.x(); y+=v.y(); z+=v.z();
                for(int axis=0;axis<3;axis++) {
                    double grid=8+16*dot(v,AXES[axis]);
                    lo[axis]=Math.min(lo[axis],(int)Math.floor(grid));
                    hi[axis]=Math.max(hi[axis],(int)Math.ceil(grid));
                }
            }
            var centre=new Point(x/8,y/8,z/8);
            var solids=new ArrayList<List<Interval>>(12);
            for(var side:SIDES) {
                tetra(solids,centre,p.get(side[0]),p.get(side[1]),p.get(side[2]));
                tetra(solids,centre,p.get(side[2]),p.get(side[3]),p.get(side[0]));
            }
            for(int j=lo[1];j<hi[1];j++)for(int k=lo[2];k<hi[2];k++)for(int i=lo[0];i<hi[0];i++) {
                int bit=1024*j+32*k+i;
                if(occupied.get(bit))continue;
                var midpoint=new Point((i-7.5)/16,(j-7.5)/16,(k-7.5)/16);
                nextSolid: for(var solid:solids) {
                    for(var interval:solid)if(!interval.overlaps(midpoint))continue nextSolid;
                    occupied.set(bit);
                    break;
                }
            }
        }
        return occupied;
    }

    private record Interval(Point normal,double min,double max,double radius) {
        boolean overlaps(Point centre) {
            double mid=dot(normal,centre);
            return mid+radius>min+1e-12 && mid-radius<max-1e-12;
        }
    }
    private static void tetra(List<List<Interval>> solids,Point a,Point b,Point c,Point d) {
        if(Math.abs(dot(subtract(b,a),cross(subtract(c,a),subtract(d,a))))<=1e-15)return;
        Point[] points={a,b,c,d};
        var axes=new ArrayList<>(List.of(AXES));
        for(int i=0;i<4;i++)for(int j=i+1;j<4;j++) {
            var edge=subtract(points[j],points[i]);
            for(var axis:AXES)axes.add(cross(edge,axis));
            for(int k=j+1;k<4;k++)axes.add(cross(edge,subtract(points[k],points[i])));
        }
        var projections=new ArrayList<Interval>(25);
        for(var axis:axes) {
            double scale=Math.max(Math.abs(axis.x()),Math.max(Math.abs(axis.y()),Math.abs(axis.z())));
            if(scale<1e-15)continue;
            var n=new Point(axis.x()/scale,axis.y()/scale,axis.z()/scale);
            double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
            for(var p:points) {
                double v=dot(n,p);
                low=Math.min(low,v);high=Math.max(high,v);
            }
            projections.add(new Interval(n,low,high,(Math.abs(n.x())+Math.abs(n.y())+Math.abs(n.z()))/32));
        }
        solids.add(projections);
    }
    private static Point subtract(Point a,Point b) {
        return new Point(a.x()-b.x(),a.y()-b.y(),a.z()-b.z());
    }
    private static Point cross(Point a,Point b) {
        return new Point(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());
    }
    private static double dot(Point a,Point b) {
        return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();
    }
}
