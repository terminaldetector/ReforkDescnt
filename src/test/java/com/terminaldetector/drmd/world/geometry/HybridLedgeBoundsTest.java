package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridLedgeBoundsTest {
    private static final Block STONE=new Block(-1,true,false,true);
    private static HybridMesh ledge(boolean raised,boolean isolated) {
        var blocks=new ArrayList<Block>();
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) for(int x=-1;x<=1;x++) {
            boolean solid=isolated ? x==0 && y==0 && z==0 : y <= (raised && z<0 ? -1 : 0);
            blocks.add(solid ? STONE : Block.AIR);
        }
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks));
    }

    private static boolean contains(HybridMesh.Bounds b, Point p) {
        return p.x()>=b.minX() && p.y()>=b.minY() && p.z()>=b.minZ()
                && p.x()<=b.maxX() && p.y()<=b.maxY() && p.z()<=b.maxZ();
    }

    @Test void liftedShelfKeepsItsClearanceWhenItBecomesAMovingBody() {
        var mesh=ledge(true,false);
        assertTrue(mesh.axisAware(),"the moving body must use the quarter-cell profile");
        var bounds=mesh.collisionBounds();
        assertTrue(bounds.size()>1 && bounds.size()<=16,"straight strips share an exact box");
        var empty=new Point(.5,.96,.04);
        var solid=new Point(.5,.62,.5);
        assertEquals(0L,HybridCellRaster.ownerAt(mesh,-1,empty.x(),empty.y(),empty.z()));
        assertNotEquals(0L,HybridCellRaster.ownerAt(mesh,-1,solid.x(),solid.y(),solid.z()));
        assertFalse(bounds.stream().anyMatch(b -> contains(b,empty)));
        assertTrue(bounds.stream().anyMatch(b -> contains(b,solid)));
        for (var cell : mesh.collisionCells()) for (var point : cell.vertices())
            assertTrue(bounds.stream().anyMatch(b -> contains(b,point)));
    }

    @Test void rockWithAPinnedBaseHasARealTaperEvenWithoutACubicBend() {
        var blocks=new ArrayList<>(java.util.Collections.nCopies(27,Block.AIR));
        blocks.set(13,STONE);
        blocks.set(4,new Block(-1,false,true,true));
        var mesh=new HybridMesh(new HybridMesh.Neighbourhood(blocks));
        assertEquals(new Point(0,0,0),mesh.vertex(0,0,0));
        assertEquals(new Point(.25,.75,.25),mesh.vertex(0,4,0));
        assertTrue(mesh.axisAware());
        var bounds=mesh.collisionBounds();
        assertFalse(bounds.stream().anyMatch(b -> contains(b,new Point(.05,.70,.05))));
        assertTrue(bounds.stream().anyMatch(b -> contains(b,new Point(.05,.04,.05))));
    }

    @Test void flatFloorKeepsOneBoxAndAFreeRockKeepsItsCurvedBounds() {
        var floor=ledge(false,false);
        assertFalse(floor.axisAware());
        assertEquals(1,floor.collisionBounds().size());
        var rock=ledge(false,true);
        assertTrue(rock.axisAware());
        assertTrue(rock.collisionBounds().size()>1);
        assertFalse(rock.collisionBounds().stream().anyMatch(b -> contains(b,new Point(.1,.1,.1))));
        assertTrue(rock.collisionBounds().stream().anyMatch(b -> contains(b,new Point(.1,.5,.5))));
    }
}
