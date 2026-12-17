package com.terminaldetector.drmd.client.update;

import java.util.List;
import java.util.Map;

/** Versions of the complete Continuum distribution. Other profiles can still be launched. */
public final class SolRequirements {
    public record Entry(String id, String expected, String actual) {
        public boolean matches() {
            return expected.equals(actual);
        }
    }

    private SolRequirements() {}

    public static List<Entry> inspect(Map<String, String> versions, int javaVersion, String packing) {
        return List.of(
                new Entry("minecraft", "1.21.1", versions.get("minecraft")),
                new Entry("java", "21", Integer.toString(javaVersion)),
                new Entry("neoforge", "21.1.219", versions.get("neoforge")),
                new Entry("bettercubicchunks", "0.1.1+mc1.21.1", versions.get("bettercubicchunks")),
                new Entry("packing", "HUGE", packing),
                new Entry("distanthorizons", "3.3.4+cubic.1", versions.get("distanthorizons")),
                new Entry("create", "6.0.10", versions.get("create")));
    }
}
