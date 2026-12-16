package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.world.enclave.CyberGolemKind;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static com.terminaldetector.drmd.client.screen.BestiaryIndex.*;
import static org.junit.jupiter.api.Assertions.*;

class BestiaryIndexTest {
    @Test void includesEveryPatrolVariantSummonAndExpeditionFormExactlyOnce() {
        var expected = new HashSet<>(Set.of("shapes_laser", "shapes_rocket", "scanner", "spider_turret",
                "oblivion_seeker", "air_mine", "reactor_keeper", "end_reactor_boss", "subspace_form", "subspace_boss",
                "cube_guard", "supporter", "prime_dragon", "prime_wither", "sky_ufo", "mothership",
                "mech_swift", "mech_strider", "mech_atlas"));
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

    @Test void pilotBlueprintsAndCrewUseTheirOwnPreviewAndAccessPaths() {
        var index = new BestiaryIndex();
        index.filter(Category.HULLS);
        assertEquals(java.util.List.of(Model.UFO, Model.CARRIER, Model.SWIFT, Model.STRIDER, Model.ATLAS),
                index.entries().stream().map(Entry::model).toList());
        assertEquals(java.util.List.of(-1, -1, 0, 1, 2), index.entries().stream().map(e -> e.model().chassis()).toList());
        index.filter(Category.DRONES);
        assertTrue(index.entries().stream().anyMatch(e -> e.model() == Model.SUPPORTER && e.role() == null));
        assertTrue(index.entries().stream().anyMatch(e -> e.model() == Model.DRONE && e.role() == AiRole.SUPPORT));
    }

    @Test void eachEggCanBeLookedUpFromOneCardAndTheAssistantDoesNotUseTheEnemyEgg() {
        var eggs = new HashSet<String>();
        for (var entry : new BestiaryIndex().entries()) {
            var item = entry.creativeItem();
            if (entry.model() == Model.SUPPORTER) assertNull(item);
            if (entry.model() == Model.DRONE) assertEquals("spawn_egg_" + entry.role().id, item);
            if (item != null && item.startsWith("spawn_egg_")) assertTrue(eggs.add(item), item);
        }
        assertTrue(eggs.containsAll(Set.of("spawn_egg_cube_guard", "spawn_egg_reactor_keeper",
                "spawn_egg_air_mine", "spawn_egg_shapes_infantry", "spawn_egg_shapes_rocket", "spawn_egg_grav")));
        assertEquals(28, eggs.size());
    }

    @Test void everyCardAndItsCreativeSearchTermExistInEnglishAndRussian() throws java.io.IOException {
        for (String locale : java.util.List.of("ru_ru", "en_us")) {
            try (var stream = getClass().getResourceAsStream("/assets/drmd/lang/" + locale + ".json")) {
                assertNotNull(stream, locale);
                var lang = JsonParser.parseString(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
                for (var entry : new BestiaryIndex().entries()) {
                    for (String field : java.util.List.of("name", "behavior", "habitat")) {
                        var key = "drmd.bestiary." + field + "." + entry.id();
                        assertTrue(lang.has(key) && !lang.get(key).getAsString().isBlank(), locale + " / " + key);
                    }
                    var item = entry.creativeItem();
                    if (item == null) continue;
                    assertTrue(lang.has("item.drmd." + item), locale + " / " + item);
                    assertNotNull(getClass().getResource("/assets/drmd/models/item/" + item + ".json"), item);
                }
            }
        }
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
