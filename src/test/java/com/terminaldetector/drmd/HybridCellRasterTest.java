package com.terminaldetector.drmd;
import com.terminaldetector.drmd.world.geometry.*;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HybridCellRasterTest {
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
        int fingerprint=1;
        for(int i=0;i<32;i++){
            var around=new ArrayList<HybridMesh.Block>();
            for(int n=0;n<27;n++)around.add(switch(random.nextInt(5)){
                case 0,1 -> HybridMesh.Block.AIR;
                case 2 -> hard;
                default -> ground;
            });
            around.set(13,i%2==0?ground:new HybridMesh.Block(random.nextLong(),true,false,true));
            var cells=new HybridMesh(new HybridMesh.Neighbourhood(around)).collisionCells();
            fingerprint=31*fingerprint+HybridCellRaster.raster(cells).hashCode();
        }
        // Generated with the original, independent per-voxel traversal in Forge 4.
        assertEquals(1927646687,fingerprint);
    }
}
