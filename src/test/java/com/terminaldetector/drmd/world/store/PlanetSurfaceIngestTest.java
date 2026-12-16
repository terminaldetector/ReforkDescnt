package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class PlanetSurfaceIngestTest {
    @Test void allProfilesAndFacesSurviveReopenWithoutReplacingColumns(@TempDir Path root) {
        var store = new SurfaceStore(new FileSectionStorage(root));
        var keys = new HashSet<Long>();
        for (var scale : PlanetScale.values()) for (var face : SurfaceChart.values()) {
            long key = face.key(scale,-1,2);
            assertTrue(keys.add(key));
            assertEquals(face.tag(scale),SurfaceChart.tag(key));
            assertFalse(SectionKey.isColumn(key));
            var tile = new SurfaceSection();
            tile.set(31,0,-27,face.tag(scale),3,0);
            store.publishChart(key,tile);
        }
        assertEquals(0,store.dirtyParentCount());
        store.close();
        var reopened = new SurfaceStore(new FileSectionStorage(root));
        assertNull(reopened.peek(SectionKey.of(0,-1,2)));
        for (long key : keys) {
            var tile = reopened.peek(key);
            assertEquals(-27.75f,tile.surfaceY(31,0));
            assertEquals(SurfaceChart.tag(key),tile.colour(31,0));
        }
        reopened.close();
    }

    @Test void negativeFacesUseTheBlockInsideTheBoundaryAndTheExposedMicroLayer() {
        long mask = MicroGrid.set(0,0,1,2);
        int[] loss = {3,0,2,1,1,2};
        for (var face:SurfaceChart.values()) {
            int row = face.row(127999);
            assertEquals(face.sign()>0 ? 127999 : -128000,row);
            assertEquals(127999,face.row(row));
            assertEquals(loss[face.ordinal()],PlanetSurfaceIngest.missingLayers(mask,face));
            assertEquals(0,PlanetSurfaceIngest.missingLayers(0,face));
        }
    }

    @Test void streamerPrioritisesTheFootprintUnderTheEyeAndSendsRepairsWithinBudget() {
        var scale=PlanetScale.REALISM;
        assertEquals(-127936,scale.earthCenterY());
        var sub = new SurfaceStreamer.Subscription();
        sub.locate(scale,scale.earthRadius()*2,scale.earthCenterY()-1030,24);
        long key=SurfaceChart.EAST.key(scale,-2,0);
        assertTrue(sub.begin(1,scale.earthRadius()*2,24,false,1)>0);
        assertEquals(1,sub.survey(1,candidate -> candidate==key));
        sub.delivered.sent(key);
        sub.finish(1,0,false);
        sub.locate(scale,-scale.earthRadius(),scale.earthCenterY(),0);
        sub.changed(key);
        assertTrue(sub.begin(3,-scale.earthRadius(),0,false,2)>0);
        var sent = new HashSet<Long>();
        assertEquals(2,sub.survey(2,sent::add));
        assertTrue(sent.contains(key));
        assertTrue(sent.contains(SurfaceChart.WEST.key(scale,0,0)));
    }

    @Test void asyncTileReadDoesNotConfusePendingAndAbsent() {
        var store = new SurfaceStore(new MemorySectionStorage());
        var queue = new ArrayDeque<Runnable>();
        var lookup = new SurfaceLookupBudget(queue::addLast);
        long tile = SurfaceChart.SOUTH.key(PlanetScale.EXTREME,0,0);
        lookup.beginPlayer(store,1);
        assertNull(lookup.read(tile));
        assertFalse(lookup.absent(tile));
        queue.removeFirst().run();
        lookup.beginPlayer(store,2);
        assertTrue(lookup.absent(tile));
        lookup.invalidate(tile);
        assertFalse(lookup.absent(tile));
    }

    @Test void unloadedMaterialOnlyWithdrawsAReachablePeak() {
        var cell = new PlanetSurfaceIngest.Cell(SurfaceChart.EAST,-16,-16);
        assertTrue(cell.touchesPeak(PlanetScale.REALISM,127998,2));
        assertFalse(cell.touchesPeak(PlanetScale.REALISM,127965,2));
    }
}
