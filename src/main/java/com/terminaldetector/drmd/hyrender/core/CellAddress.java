package com.terminaldetector.drmd.hyrender.core;

/**
 * Full-width block coordinates in a world or body frame. The platform assigns
 * a fresh generation when it binds that owner. No chunk packing or Y truncation.
 */
public record CellAddress(long generation, int x, int y, int z) {
    /**
     * Check on the owner thread before publishing asynchronous work. Identity also
     * rejects unload/reload at the same address with an identical persisted revision.
     */
    public boolean accepts(CellSnapshot captured, CellAddress currentOwner, CellSnapshot current) {
        return captured != null && captured == current && equals(currentOwner);
    }
}
