package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.mega.SkyUfoMothership;
import com.terminaldetector.drmd.world.mega.SkyUfoShape;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;

import static com.terminaldetector.drmd.world.mega.SkyUfoMothership.*;
import static org.junit.jupiter.api.Assertions.*;

class SkyUfoMothershipTest {
    private record Point(int x, int y, int z) {}

    @Test void allFourBaysJoinTheHullAndLeaveOpenApproaches() {
        var unseen = new HashSet<Point>();
        var roots = new ArrayDeque<Point>();
        int docks = 0;
        for (int x = -16; x <= 16; ++x) for (int z = -16; z <= 16; ++z) for (int y = -5; y <= 6; ++y) {
            var part = SkyUfoMothership.classify(x,y,z);
            if (part == null) continue;
            assertTrue(Math.abs(x) <= HALF_SPAN && Math.abs(z) <= SkyUfoShape.MAJOR
                    && y >= -SkyUfoShape.MINOR && y <= SkyUfoShape.MINOR + 1);
            assertTrue(Math.abs(x) >= 8 && Math.abs(z) >= 4, "keep the deck and camera axes clear");
            var p = new Point(x,y,z);
            unseen.add(p);
            switch (SkyUfoShape.classify(x,y,z)) {
                case OUTER_HULL, INNER_SHELL, GLASS -> roots.add(p);
                default -> {}
            }
            if (part == Part.DOCK) {
                docks++;
                assertEquals(BAY_X, Math.abs(x));
                assertEquals(BAY_Z, Math.abs(z));
                assertEquals(BAY_Y, y);
                for (int dx=-1; dx<=1; dx++) for (int dz=-1; dz<=1; dz++)
                    for (int h=-4; h<BAY_Y; h++) assertNull(classify(x+dx,h,z+dz));
            }
        }
        assertEquals(4, docks);
        while (!roots.isEmpty()) {
            var p = roots.remove();
            if (!unseen.remove(p)) continue;
            for (int d : new int[]{1,-1}) {
                roots.add(new Point(p.x+d,p.y,p.z));
                roots.add(new Point(p.x,p.y+d,p.z));
                roots.add(new Point(p.x,p.y,p.z+d));
            }
        }
        assertTrue(unseen.isEmpty(), "every bay and fin must have a face-connected path to the hull");
    }

    @Test void dockingPersistsUntilRestoredButNeverResurrectsAnEscort() {
        assertTrue(returnToBay(false, 1, true, 20, 20));
        assertTrue(returnToBay(false, 1, false, 11, 20));
        assertFalse(returnToBay(false, 1, false, 12, 20));
        assertTrue(returnToBay(true, 1, false, 19, 20));
        assertFalse(returnToBay(true, 1, false, 20, 20));
        assertFalse(returnToBay(true, 0, true, 1, 20));
        assertFalse(returnToBay(true, CAPACITY, true, 0, 20));
    }
}
