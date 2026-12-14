package com.terminaldetector.drmd.world.store;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceInterestTest {
    @Test void aBlockedFoldDoesNotStarveAnUpdatedNeighbourOrAForwardApron() {
        var interest = new SurfaceInterest();
        interest.move(-160,0);
        interest.move(-32,0);
        long blocked = SectionKey.of(1,-1,0), ready = SectionKey.of(0,-3,0);
        interest.changed(blocked);
        interest.changed(ready);
        interest.changed(ready);
        assertTrue(interest.revision(key -> key == ready));
        assertTrue(interest.revision(key -> key == blocked));
        assertFalse(interest.revision(key -> true));
        var sent = new HashSet<Long>();
        assertEquals(1,interest.extend(1,sent::add));
        assertTrue(sent.contains(SectionKey.of(0,-2,-2)));
        sent.clear();
        assertEquals(24,interest.extend(100,sent::add));
    }

    @Test void orbitingObserverStillReceivesEditsInsideTheFixedEarthSurvey() {
        var interest = new SurfaceInterest();
        interest.move(18_000, -11_000);
        long ingress = SectionKey.of(0, -1, 1);
        interest.watchEarth(true);
        interest.changed(ingress);
        assertTrue(interest.hasRevisions());
        assertTrue(interest.revision(key -> key == ingress));
        assertFalse(interest.hasRevisions());
        interest.watchEarth(false);
        interest.changed(ingress);
        assertFalse(interest.revision(key -> true));
    }
}
