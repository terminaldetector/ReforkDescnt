package com.terminaldetector.drmd.hyrender.core;

import com.terminaldetector.drmd.hyrender.core.BoreStroke.Point;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoreStrokeTest {
    @Test void bothEndsAndAllThreeSeamsSurviveBudgetPauses() {
        var a = new Point(-14.5,523265.5,17.5);
        var b = new Point(-18.5,523261.5,13.5);
        var s = new BoreStroke(a,b,2.35,null);
        var visited = new HashSet<Point>();
        int writes=0, pauses=0;
        while (!s.complete()) {
            for (int count=0;count<13 && !s.complete();count++) {
                int x=s.coordinate(0),y=s.coordinate(1),z=s.coordinate(2);
                assertTrue(visited.add(new Point(x,y,z)));
                long saved=s.keep(x,y,z);
                if (saved!=-1) writes++;
                for (int bit=0;bit<64;bit++) {
                    double dx=x+(bit%4+.5)*.25-a.x(),dy=y+(bit/16+.5)*.25-a.y(),dz=z+((bit/4)%4+.5)*.25-a.z();
                    double t=Math.clamp((dx+dy+dz)/3,-4,0);
                    boolean outside=(dx-t)*(dx-t)+(dy-t)*(dy-t)+(dz-t)*(dz-t)>2.35*2.35;
                    assertEquals(outside,(saved & 1L<<bit)!=0);
                }
                s.advance();
            }
            pauses++;
        }
        assertTrue(writes>128 && pauses>1);
        assertTrue(visited.contains(aFloor(a)) && visited.contains(aFloor(b)));
        assertEquals(visited.size(),s.visited());
    }
    private static Point aFloor(Point p) {
        return new Point(Math.floor(p.x()),Math.floor(p.y()),Math.floor(p.z()));
    }

    @Test void overlappingParallelPassesJoinButGapsTurnsAndUnfinishedContactsDoNot() {
        var start = new Point(0,0,0);
        var end = new Point(0,0,2);
        var prior = new BoreStroke(start,end,1,null);
        var a = new Point(1.8,0,0);
        var b = new Point(1.8,0,2);
        assertFalse(new BoreStroke(a,b,1,prior).joined());
        while (!prior.complete()) prior.advance();
        var joined = new BoreStroke(a,b,1,prior);
        assertTrue(joined.joined());
        // The lip at x=.875, y=.875, z=.125 is outside both original spheres.
        assertEquals(0,joined.keep(0,0,0) & (1L<<51));
        assertNotEquals(0,new BoreStroke(a,b,1,null).keep(0,0,0) & (1L<<51));
        assertFalse(new BoreStroke(new Point(9,0,0),new Point(9,0,2),1,prior).joined());
        assertFalse(new BoreStroke(a,start,1,prior).joined());
        assertFalse(new BoreStroke(a,b,2,prior).joined());
        assertThrows(IllegalArgumentException.class,() -> new BoreStroke(a,b,Double.NaN,prior));
    }
}
