package com.terminaldetector.drmd.client.input;

/** One right-button press has exactly one owner until release. */
final class FlightUsePress {
    enum Route { VANILLA, CONTROL, MODULE }
    private Route route;
    void route(Route candidate) { if (route == null) route = candidate; }
    boolean claimed() { return route != null; }
    boolean module() { return route == Route.MODULE; }
    boolean consumed() { return route == Route.CONTROL || module(); }
    void release() { route = null; }
}
