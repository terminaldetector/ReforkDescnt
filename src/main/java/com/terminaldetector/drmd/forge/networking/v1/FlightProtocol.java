package com.terminaldetector.drmd.forge.networking.v1;

/** Protocol 3 adds dimension- and portal-scoped flight edits to the shared seven-slot layout.
 * Both loaders reject older peers before a flight edit can be misinterpreted. */
final class FlightProtocol {
    static final int VERSION = 3;
    private FlightProtocol() {}
}
