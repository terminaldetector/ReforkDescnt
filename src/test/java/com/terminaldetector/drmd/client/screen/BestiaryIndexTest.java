package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.world.enclave.CyberGolemKind;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static com.terminaldetector.drmd.client.screen.BestiaryIndex.*;
import static org.junit.jupiter.api.Assertions.*;

class BestiaryIndexTest {
    @Test void includesEveryPatrolVariantAndBothExpeditionFormsExactlyOnce() {
        var expected = new HashSet<>(Set.of("shapes_laser", "shapes_rocket", "scanner", "spider_turret",
                "oblivion_seeker", "air_mine", "reactor_keeper", "end_reactor_boss", "subspace_form", "subspace_boss"));
        for (var kind : CyberGolemKind.values()) expected.add("golem_" + kind.id);
        for (var role : AiRole.values()) expected.add("drone_" + role.id);
        for (var kind : FlightEnemyKind.values()) expected.add(kind.id);
        for (var t : TripodClass.values()) expected.add(t == TripodClass.LIGHT ? "tripod" : "tripod_" + t.id());
        var entries = new BestiaryIndex().entries();
        for (var entry : entries) {
            assertTrue(expected.remove(entry.id()), entry.id());
            if (entry.model() == Model.GOLEM) {
                assertNotNull(entry.golem());
                assertEquals("golem_" + entry.golem().id, entry.id());
                assertEquals(entry.golem() == CyberGolemKind.ARCHON ? Category.SPECIAL : Category.GROUND, entry.category());
            }
            if (entry.flight() != null) {
                assertEquals(entry.flight().defaultRole, entry.role());
                assertEquals(entry.flight().id, entry.id());
            }
            if (entry.walker() != null) assertTrue(entry.walker().health > 0 && entry.walker().height() > 0);
        }
        assertTrue(expected.isEmpty(), expected.toString());
    }

    @Test void filteringPreservesTheSelectedVariantAndNeverLeavesAnEmptyCategory() {
        var index = new BestiaryIndex();
        int count = index.entries().size();
        int seen = 0;
        for (var category : Category.values()) {
            if (category == Category.ALL) continue;
            index.filter(category);
            assertFalse(index.entries().isEmpty());
            assertTrue(index.entries().stream().allMatch(entry -> entry.category() == category));
            seen += index.entries().size();
            index.select(-1);
            var last = index.current();
            index.filter(Category.ALL);
            assertSame(last, index.current());
            index.filter(category);
            assertEquals(index.entries().size() - 1, index.selected());
        }
        assertEquals(count, seen);
    }

    @Test void wrappedNavigationKeepsSelectionOnAnAccessibleRowAfterResize() {
        var index = new BestiaryIndex();
        for (int rows : new int[]{1, 8, 13, 30}) {
            for (int i = -1; i <= index.entries().size(); i++) {
                index.select(i);
                int first = index.first(rows);
                assertTrue(first >= 0 && first <= index.selected() && first + rows > index.selected());
                assertEquals(Math.floorMod(i, index.entries().size()), index.selected());
            }
        }
    }
}
