package com.terminaldetector.drmd.world.compat;

/** Invoked only on the server thread inside a synchronous chunk save. */
public interface CubicSaveAccess {
    boolean drmd$applyReadyCubes();
    void drmd$flushAppliedCubes();
}
