package com.terminaldetector.drmd.world.compat;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubicDhSortBudgetTest {
    static final class Source {
        boolean room;
        public boolean canQueueRetrievalNow() { return room; }
    }
    static final class Section {
        public volatile boolean loadedWithoutData;
        public boolean renderDataDirty;
    }

    @Test void busyQueueKeepsProgressPollingAndAcceptsWorkAsSoonAsThereIsSpace() {
        var source = new Source();
        var budget = new CubicDhSortBudget(MethodHandles.lookup(),source);
        assertFalse(budget.defer(0));
        assertTrue(budget.defer(100_000_000));
        assertFalse(budget.defer(1_000_000_000));
        source.room = true;
        assertFalse(budget.defer(1_100_000_000));
        assertFalse(budget.defer(1_100_000_001));
    }

    @Test void preservesOrderDirtyAndNewSections() {
        var budget = new CubicDhSortBudget(MethodHandles.lookup(),new Source());
        var sections = new ArrayList<Section>();
        var expected = new ArrayList<Section>();
        for (int i=0; i<1000; i++) {
            var item = new Section();
            item.loadedWithoutData = i%3!=0;
            item.renderDataDirty = i%5==0;
            sections.add(item);
            if (i%3==0 || i%5==0) expected.add(item);
        }
        budget.prune(sections);
        assertEquals(expected,sections);
    }

    @Test void unsupportedBindingLeavesTheNativePathAlone() {
        var budget = new CubicDhSortBudget(MethodHandles.lookup(),new Object());
        var sections = new ArrayList<>(java.util.Collections.nCopies(40, new Object()));
        budget.prune(sections);
        assertEquals(40,sections.size());
        assertFalse(budget.defer(1));
        assertFalse(budget.defer(2));
    }
}
