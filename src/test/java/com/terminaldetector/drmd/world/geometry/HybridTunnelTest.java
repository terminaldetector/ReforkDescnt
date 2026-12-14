package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridTunnelTest {
    // Cyclic local axes are tunnel length, normal into the void and width.
    private static HybridMesh tunnel(int axis, int origin, boolean brace) {
        var blocks = new Block[27];
        int[] steps = {1,9,3};
        for (int along=-1; along<=1; along++) {
            var relief = (origin+along)%2==0 ? HybridMaterialPolicy.Relief.SOFT : HybridMaterialPolicy.Relief.HARD;
            var rock = new Block(-1,true,false,true,List.of(),HybridMesh.LogAxis.NONE,relief);
            for (int up=-1; up<=1; up++) for (int across=-1; across<=1; across++) {
                int i=13+along*steps[axis]+up*steps[(axis+1)%3]+across*steps[(axis+2)%3];
                blocks[i] = up==1 && across==0 ? Block.AIR : rock;
            }
        }
        if (brace) blocks[13+steps[(axis+1)%3]]=new Block(-1,false,true,true);
        return new HybridMesh(new HybridMesh.Neighbourhood(Arrays.asList(blocks)));
    }

    private static Point wall(HybridMesh mesh,int axis,int along,int across) {
        return switch (axis) {
            case 0 -> mesh.vertex(along,4,across);
            case 1 -> mesh.vertex(across,along,4);
            default -> mesh.vertex(4,across,along);
        };
    }

    private static double at(Point p,int axis) {
        return axis%3==0 ? p.x() : axis%3==1 ? p.y() : p.z();
    }

    @Test void caveAndShaftWallsCurveIntoRockAcrossAllSignedSectionSeams() {
        for (int axis=0;axis<3;axis++) {
            var a=tunnel(axis,-17,false);
            var b=tunnel(axis,-16,false);
            for (int i=0;i<=4;i++) {
                Point end=wall(a,axis,4,i), start=wall(b,axis,0,i);
                for (int d=0;d<3;d++)
                    assertEquals(at(end,d),at(start,d)+(d==axis?1:0),1e-12);
            }
            Point rim=wall(a,axis,4,0), centre=wall(a,axis,4,2);
            double radius=(.5-at(rim,axis+2))*Math.sqrt(2);
            assertEquals(1.5-radius,at(centre,axis+1),1e-12);
            assertTrue(at(centre,axis+1)<at(rim,axis+1));
            assertTrue(a.collisionCells().stream().anyMatch(cell -> cell.vertices().contains(centre)));
            var rendered=a.faces().stream().flatMap(f -> f.vertices().stream())
                    .filter(v -> v.position().equals(centre)).findFirst().orElseThrow();
            assertEquals(1,at(rendered.normal(),axis+1),1e-12);
        }
    }

    @Test void rasterLeavesTheArcClearAndAPlacedBracePinsTheWholeInterface() {
        var floor=tunnel(0,-17,false);
        assertTrue(floor.axisAware(),"moving bodies must use the curved quarter cells");
        assertFalse(floor.collisionBounds().stream().anyMatch(b -> b.minZ()<.51 && b.maxZ()>.51 && b.maxY()>=1.22));
        assertNotEquals(0L,HybridCellRaster.ownerAt(floor,-1,.5,1.04,.5));
        assertEquals(0L,HybridCellRaster.ownerAt(floor,-1,.5,1.22,.5));
        var supported=tunnel(0,-17,true);
        for (int x=0;x<=4;x++) for (int z=0;z<=4;z++)
            assertEquals(new Point(x*.25,1,z*.25),supported.vertex(x,4,z));
    }
}
