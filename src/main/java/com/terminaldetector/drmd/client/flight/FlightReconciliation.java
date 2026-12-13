package com.terminaldetector.drmd.client.flight;

/** Bound divergence before the player's column leaves the server's view in cubic flight. */
final class FlightReconciliation {
    private FlightReconciliation() {}

    static double stepLimit(double distance, boolean cubicFreeFlight) {
        // Leave normal small prediction errors and contacts on the original smoothing path.
        return cubicFreeFlight ? Math.clamp(distance * .25, .2, 2.5) : .2;
    }

    static boolean waitForClient(double remainingSquared, double movedSquared, boolean loadingBlocked) {
        return remainingSquared > 6 * 6 && (loadingBlocked || movedSquared > 1e-10);
    }
}
