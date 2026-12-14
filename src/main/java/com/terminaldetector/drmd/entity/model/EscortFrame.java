package com.terminaldetector.drmd.entity.model;

import com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Slot;

/** Physical dimensions in metres shared by the moving panels, picks and crash rig.
 * All four fit the carrier's existing 0.9 m launch and navigation clearance. */
record EscortFrame(double keelMass, double height, double tail, double nose,
                   double span, double finHeight, double chord, double finMass) {
    private static final EscortFrame SHIELD = new EscortFrame(4.9,.153,.348,.311,.369,.128,.173,.98);
    private static final EscortFrame TWIN = new EscortFrame(5.7,.181,.391,.347,.309,.211,.157,1.36);
    private static final EscortFrame MANTA = new EscortFrame(2.7,.089,.329,.404,.406,.061,.152,.42);
    private static final EscortFrame TENDER = new EscortFrame(4.2,.190,.358,.304,.359,.139,.191,.76);

    static EscortFrame of(Slot slot) {
        return switch (slot) {
            case GUNNER -> SHIELD;
            case MISSILE -> TWIN;
            case LASER -> MANTA;
            case SUPPORT -> TENDER;
        };
    }
}
