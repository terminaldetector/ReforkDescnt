package com.terminaldetector.drmd.client.sky;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BeltSurfaceTest {
    private static int area(BeltSurface.Quad q) {
        int dx = q.x1()-q.x0(), dy = q.y1()-q.y0(), dz = q.z1()-q.z0();
        return dx*dy + dy*dz + dz*dx;
    }

    @Test void exposedMaterialsKeepTheirSeamWithoutDrawingTheBuriedFaces() {
        var grid = new BeltSurface(List.of(new BeltSurface.Cell(-1,0,0,1), new BeltSurface.Cell(0,0,0,2)));
        var faces = grid.quads(false);
        assertEquals(10, faces.size());
        assertTrue(faces.stream().noneMatch(q -> q.face() / 2 == 0 && q.x0() == 0));
        assertEquals(5, faces.stream().filter(q -> q.material() == 2).count());
    }

    @Test void aDockEntranceAndItsInteriorSurviveBothLevels() {
        var cells = new ArrayList<BeltSurface.Cell>();
        for (int x = 0; x < 9; x++) for (int y = -3; y < 6; y++) for (int z = -3; z < 6; z++) {
            if (y >= 0 && y < 3 && z >= 0 && z < 3) continue;
            cells.add(new BeltSurface.Cell(x,y,z,1));
        }
        var grid = new BeltSurface(cells);
        for (boolean distant : new boolean[]{true,false}) {
            var faces = grid.quads(distant);
            assertEquals(4*9*9 + 2*(81-9) + 4*3*9, faces.stream().mapToInt(BeltSurfaceTest::area).sum());
            assertEquals(16, faces.size());
            assertTrue(faces.stream().noneMatch(q -> q.face()/2 == 0 && q.y0() < 3 && q.y1() > 0
                    && q.z0() < 3 && q.z1() > 0));
        }
    }

    @Test void wingEnvelopeIsMeasuredFromItsSocketAndCoarseCellsStayInsideTheHull() {
        var cells = new ArrayList<BeltSurface.Cell>();
        int lamp = BeltSurface.LIGHT | 2;
        for (int x = 0; x <= 90; x++) for (int z = -22; z <= 22; z++)
            cells.add(new BeltSurface.Cell(x,0,z, x == 90 && z == 22 ? lamp : 1 + ((x+z)&1)));
        var grid = new BeltSurface(cells);
        assertEquals(45.5, grid.centre(0));
        assertEquals(.5, grid.centre(2));
        var distant = grid.quads(true);
        assertTrue(distant.size() < grid.quads(false).size()/4);
        assertEquals(2*(91*45 + 91 + 45), distant.stream().mapToInt(BeltSurfaceTest::area).sum());
        assertTrue(distant.stream().anyMatch(q -> q.material()==lamp && q.x1()==91 && q.z1()==23));
    }
}
