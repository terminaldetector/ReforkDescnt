package com.terminaldetector.drmd.world.compat;

/** True only while a large proto column has never exposed its writable post-processing slots. */
public interface DeferredPostProcessing {
    boolean drmd$unallocatedPostSlots();
}
