package com.terminaldetector.drmd.world.subspace;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.subspace.SubspaceLayout.*;
import static org.junit.jupiter.api.Assertions.*;

class SubspaceLayoutTest {
    private record Point(int x,int y,int z) {}
    private final Map<Point,Kind> world = new HashMap<>();

    SubspaceLayoutTest() {
        for (var c:cells()) world.put(new Point(c.x(),c.y(),c.z()),c.kind());
    }

    @Test void boundedUniquePlan() {
        assertTrue(cells().size()<=12_000);
        assertEquals(cells().size(),world.size());
        for (var c:cells()) {
            assertTrue(c.x()>=-18 && c.x()<=18 && c.y()>=-12 && c.y()<=14 && c.z()>=-3 && c.z()<=48);
            assertNotNull(c.kind());
        }
        assertThrows(UnsupportedOperationException.class, () -> cells().clear());
    }

    @Test void panelsAndBevelsBondByFacesToOneStructure() {
        var unseen=new HashSet<>(world.keySet());
        var queue=new ArrayDeque<Point>();
        queue.add(new Point(VAULT_X,VAULT_Y,VAULT_Z));
        while (!queue.isEmpty()) {
            var p=queue.remove();
            if (!unseen.remove(p)) continue;
            for (int d=-1;d<=1;d+=2) {
                queue.add(new Point(p.x+d,p.y,p.z));
                queue.add(new Point(p.x,p.y+d,p.z));
                queue.add(new Point(p.x,p.y,p.z+d));
            }
        }
        assertEquals(0,unseen.size(),"detached blocks");
    }

    @Test void equipmentHasClearanceAndSupport() {
        for (var k:new Kind[]{Kind.ENERGY, Kind.CACHE, Kind.VAULT}) {
            assertEquals(1,world.values().stream().filter(k::equals).count());
            var c=cells().stream().filter(p->p.kind()==k).findFirst().orElseThrow();
            assertNotNull(world.get(new Point(c.x(),c.y()-1,c.z())));
            assertNull(world.get(new Point(c.x(),c.y()+1,c.z())));
        }
        assertEquals(Kind.ENERGY,world.get(new Point(ENERGY_X,ENERGY_Y,ENERGY_Z)));
        assertEquals(Kind.CACHE,world.get(new Point(CACHE_X,CACHE_Y,CACHE_Z)));
        assertEquals(Kind.VAULT,world.get(new Point(VAULT_X,VAULT_Y,VAULT_Z)));
        for(int y=0;y<=1;y++) {
            for(int x=7;x<12;x++) {
                assertNull(world.get(new Point(-x,6+y,17)));
                assertNull(world.get(new Point(x,-5+y,17)));
            }
            for(int z=36;z<46;z++) assertNull(world.get(new Point(0,1+y,z)));
        }
    }

    @Test void bossAndPortalVolumesClear() {
        for (var p:world.keySet()) {
            int dx=p.x-BOSS_X, dy=p.y-BOSS_Y, dz=p.z-BOSS_Z;
            assertTrue(dx*dx+dy*dy+dz*dz>=64);
            if (Math.abs(p.z)<=3) assertTrue(Math.abs(p.x)>2 || p.y< -2 || p.y>4);
        }
    }

    @Test void twoWideFlightPathsReachArenaThroughSeparateChambers() {
        assertTrue(world.keySet().stream().anyMatch(p -> p.x==0 && p.y==0 && p.z>5 && p.z<17));
        for (int side:new int[]{-1,1}) {
            int x=0, y=0;
            for (int z=0;z<=36;z++) {
                // Sweep a three-block hull along each axis, including elbows.
                free(x,y,z);
                double t=Math.min(1, Math.min(Math.max(0,z-2)/11.0,Math.max(0,33-z)/12.0));
                int tx=(int)Math.round(t*7*side);
                int ty=(int)Math.round(t*(side<0 ? 6 : -5));
                while (x!=tx) { x+=Integer.signum(tx-x); free(x,y,z); }
                while (y!=ty) { y+=Integer.signum(ty-y); free(x,y,z); }
            }
        }
    }

    private void free(int x,int y,int z) {
        for(int dx=-1;dx<=1;dx++) for(int dy=-1;dy<=1;dy++) for(int dz=-1;dz<=1;dz++) {
            var p=new Point(x+dx,y+dy,z+dz);
            assertNull(world.get(p),p::toString);
        }
    }
}
