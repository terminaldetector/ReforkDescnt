package com.terminaldetector.drmd.forge.networking.v1;

/** Protocol 2 carries the pilot UUID in weapon_load and shares seven inventory slots.
 * Refuse incompatible peers during negotiation, before the first menu or tracked entity. */
final class FlightProtocol {
    static final int VERSION = 2;
    private FlightProtocol() {}
}
