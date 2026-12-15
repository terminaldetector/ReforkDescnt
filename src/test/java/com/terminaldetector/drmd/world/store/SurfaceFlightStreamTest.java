package com.terminaldetector.drmd.world.store;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceFlightStreamTest {
    @Test void pilotsShareOneBackgroundReadAndImmutablePacketUntilEdit() {
        var storage = new MemorySectionStorage();
        var section = new SurfaceSection();
        section.set(0,0,80,0);
        long key = SectionKey.of(0, 5, -1);
        storage.write(key, section.toBytes());
        var pending = new ArrayDeque<Runnable>();
        var budget = new SurfaceLookupBudget(pending::add);
        var store = new SurfaceStore(storage);
        for (int i=0; i<12; i++) {
            budget.beginPlayer(store, 1);
            assertNull(budget.packet(key));
        }
        assertEquals(1, pending.size());
        pending.remove().run();
        budget.beginPlayer(store, 2);
        byte[] packet = budget.packet(key);
        assertNotNull(packet);
        assertNull(store.resident(key), "streaming must never evict dirty sections");
        assertSame(packet, budget.packet(key));
        // Invalidation targets one tile, and queued network buffers remain immutable.
        var live = store.section(key);
        live.set(0,0,76,0);
        budget.invalidate(key);
        byte[] revised = budget.packet(key);
        assertNotSame(packet, revised);
        assertEquals(80, SurfaceSection.fromBytes(packet).height(0,0));
        assertEquals(76, SurfaceSection.fromBytes(revised).height(0,0));
    }

    @Test void staleOrAbandonedReadsCannotPublishAfterEditsOrChangingSave() {
        var storage = new MemorySectionStorage();
        var pending = new ArrayDeque<Runnable>();
        var budget = new SurfaceLookupBudget(pending::add);
        var store = new SurfaceStore(storage);
        long key = SectionKey.of(0,1,2);
        storage.write(key, new SurfaceSection().toBytes());
        budget.beginPlayer(store, 1);
        assertNull(budget.packet(key));
        pending.remove().run();
        budget.invalidate(key);
        storage.delete(key);
        budget.revisionsOnly(store, 3);
        assertNull(budget.packet(key));
        for (int i=0; i<40; i++) {
            budget.beginPlayer(store, 4);
            for (int n=0; n<8; n++) budget.packet(SectionKey.of(0,i,n));
        }
        assertEquals(SurfaceLookupBudget.MAX_IN_FLIGHT, pending.size());
        var next = new SurfaceStore(new MemorySectionStorage());
        budget.revisionsOnly(next, 0);
        pending.forEach(Runnable::run);
        budget.revisionsOnly(next, 1);
        assertNull(budget.packet(key));
    }

    @Test void immediateFirstSurveyFollowsSectionCrossingsAndRespectsPlayerCaps() {
        var sub = new SurfaceStreamer.Subscription();
        var known = new HashSet<Long>();
        int count = 0;
        for (int t=1; t<=20; t++) {
            int x = 502 + t * 4;
            int allowance = sub.begin(t,x,50,false,SurfaceStreamer.MAX_PACKETS);
            if (allowance == 0) continue;
            assertTrue(allowance <= SurfaceStreamer.VISIT);
            int n = sub.survey(allowance, known::add);
            assertTrue(known.contains(SectionKey.of(0, SectionKey.sectionOf(x,0),0)));
            sub.finish(n,0,false);
            count += n;
        }
        assertEquals(SurfaceStreamer.CRUISE_PACKETS,count);
        assertEquals(count,known.size());
        assertTrue(known.containsAll(Arrays.asList(SectionKey.of(0,0,0),SectionKey.of(0,1,0))));
    }

    @Test void aNewLocalMeasurementWakesAStationaryViewerButDistantChangesDoNot() {
        var sub = new SurfaceStreamer.Subscription();
        assertTrue(sub.begin(1,0,0,false,3)>0);
        sub.finish(0,0,false);
        sub.changed(SectionKey.of(0,90,55));
        assertEquals(0,sub.begin(3,0,0,false,3));
        sub.changed(SectionKey.of(0,0,1));
        assertTrue(sub.begin(4,0,0,false,3)>0);
    }

    @Test void observeEditsBetweenSurveysEvenWhenTheDiskQuotaIsSpent() {
        var sub = new SurfaceStreamer.Subscription();
        long key = SectionKey.of(0,20,21);
        sub.begin(1,20*512,21*512,false,3);
        sub.finish(1,8,false);
        sub.begin(3,20*512,21*512,false,3);
        sub.finish(0,8,false);
        assertEquals(0,sub.coldBudget());
        sub.interest.changed(key);
        int allowance = sub.begin(5,20*512,21*512,false,3);
        assertEquals(1,sub.survey(allowance,k -> {
            if (k != key) return false;
            sub.interest.delivered(key);
            return true;
        }));
        assertFalse(sub.interest.hasRevisions());
    }
}
