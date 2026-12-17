package com.terminaldetector.drmd.client.update;

import java.util.Map;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SolRequirementsTest {
    private static final Map<String, String> PACK = Map.of(
        "minecraft", "1.21.1", "neoforge", "21.1.219",
        "bettercubicchunks", "0.1.1+mc1.21.1", "create", "6.0.10", "distanthorizons", "3.3.4+cubic.1");

    @Test void matchingProfileIsSilent() {
        assertTrue(SolRequirements.inspect(PACK, 21, "HUGE").stream().allMatch(SolRequirements.Entry::matches));
    }

    @Test void missingCreateStockDhAndTallAreAllReported() {
        var versions = new HashMap<>(PACK);
        versions.remove("create");
        versions.put("distanthorizons", "3.3.4");
        var issues = SolRequirements.inspect(versions, 21, "TALL").stream()
                .filter(row -> !row.matches()).map(SolRequirements.Entry::id).toList();
        assertEquals(java.util.List.of("packing", "distanthorizons", "create"), issues);
    }
}
