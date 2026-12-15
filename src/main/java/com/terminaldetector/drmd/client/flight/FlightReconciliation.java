package com.terminaldetector.drmd.client.flight;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;

/** Bound divergence before the player's column leaves the server's view in cubic flight. */
final class FlightReconciliation {
    private FlightReconciliation() {}

    // Much tighter than the contact correction threshold. Even a small difference
    // in velocity needs replay because thrust and drag depend on the prior speed.
    static boolean matches(Vec3 feet, Vec3 velocity, Vec3 serverFeet, Vec3 serverVelocity) {
        return deltaSquared(feet,serverFeet) <= 1e-10
                && deltaSquared(velocity,serverVelocity) <= 1e-8;
    }

    private static double deltaSquared(Vec3 a, Vec3 b) {
        double x = a.x()-b.x(), y = a.y()-b.y(), z = a.z()-b.z();
        return x*x + y*y + z*z;
    }

    static double stepLimit(double distance, boolean cubicFreeFlight) {
        // Leave normal small prediction errors and contacts on the original smoothing path.
        return cubicFreeFlight ? Math.clamp(distance * .25, .2, 2.5) : .2;
    }

    static boolean waitForClient(double remainingSquared, double movedSquared, boolean loadingBlocked) {
        return remainingSquared > 6 * 6 && (loadingBlocked || movedSquared > 1e-10);
    }
}
