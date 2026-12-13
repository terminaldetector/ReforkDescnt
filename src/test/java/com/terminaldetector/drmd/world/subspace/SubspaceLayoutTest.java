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
        for (var c:legacyCells()) world.put(new Point(c.x(),c.y(),c.z()),c.kind());
    }

    @Test void densePlacementStillAcceptsOldCursors() {
        assertEquals(6229,legacyCells().size());
        assertTrue(legacyCells().stream().noneMatch(c->c.kind().mirror()));
    }

    @Test void newRoutesHaveOnlyStationsAndThreeJoinedMirrorWalls() {
        assertTrue(cells().size()<400);
        assertThrows(UnsupportedOperationException.class,()->cells().clear());
        world.clear();
        for(var c:cells()) {
            assertTrue(contains(c.x(),c.y(),c.z()));
            assertNull(world.put(new Point(c.x(),c.y(),c.z()),c.kind()));
        }
        verifyStations(cells());
        bossAndPortalVolumesClear();
        for(int z=0;z<=41;z++)free(0,0,z);
        for(int h=-2;h<=2;h++)for(int i=-2;i<=2;i++){
            assertEquals(Kind.MIRROR_EAST,world.get(new Point(7,h,28+i)));
            assertEquals(Kind.MIRROR_WEST,world.get(new Point(13,h,28+i)));
            assertEquals(Kind.MIRROR_NORTH,world.get(new Point(10+i,h,31)));
        }
        for(int z=22;z<=29;z++)free(10,0,z);
    }

    @Test void everyShortcutHasTwoUnobstructedApproaches() {
        var routes=new HashSet<java.util.List<Anchor>>();
        for(int i=0;i<VARIANTS;i++){
            var near=shortcutEnd(i,false);
            var far=shortcutEnd(i,true);
            assertTrue(routes.add(java.util.List.of(near,far)));
            assertTrue(near.z()+5<far.z());
            for(var a:java.util.List.of(near,far)){
                assertTrue(contains(a.x()-2,a.y()-2,a.z()-2) && contains(a.x()+2,a.y()+2,a.z()+2));
                for(var b:cells())assertFalse(Math.abs(a.x()-b.x())<=2 && Math.abs(a.y()-b.y())<=2
                        && Math.abs(a.z()-b.z())<=2,()->a+" blocked by "+b);
            }
        }
        assertThrows(IllegalArgumentException.class,()->shortcutEnd(-1,false));
        assertThrows(IllegalArgumentException.class,()->shortcutEnd(VARIANTS,true));
    }

    @Test void boundedUniquePlan() {
        assertTrue(legacyCells().size()<=12_000);
        assertEquals(legacyCells().size(),world.size());
        for (var c:legacyCells()) {
            assertTrue(c.x()>=-18 && c.x()<=18 && c.y()>=-12 && c.y()<=14 && c.z()>=-3 && c.z()<=48);
            assertNotNull(c.kind());
        }
        assertThrows(UnsupportedOperationException.class, () -> legacyCells().clear());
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
        verifyStations(legacyCells());
    }
    private void verifyStations(java.util.List<Cell> plan) {
        for (var k:new Kind[]{Kind.ENERGY, Kind.CACHE, Kind.VAULT}) {
            assertEquals(1,world.values().stream().filter(k::equals).count());
            var c=plan.stream().filter(p->p.kind()==k).findFirst().orElseThrow();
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
