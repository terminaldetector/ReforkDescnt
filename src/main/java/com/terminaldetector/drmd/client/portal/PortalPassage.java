package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.world.portal.PortalCrossing;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;

/** A local flight step can cross the near plane one or more frames before the remote arrival.
 * Keep the visible opening in front of the eye during that interval. Pure rendering arithmetic. */
final class PortalPassage {
    private PortalPassage() {}

    // Allow a few predicted frames of high-speed flight. Never continue across a location jump.
    static final double RANGE = 6;
    static final double MASK_DISTANCE = .125;
    static final long MAX_NANOS = 350_000_000L;

    /** Positive results shift the aperture along the traveller's inward direction.
     * The original approach sample stays fixed until the view is acknowledged or expires. */
    static double advance(Vec3 previous, Vec3 eye, Vec3 plane, Vec3 normal, double halfOpening,
                          long elapsed, double inwardLook) {
        if (elapsed < 0 || elapsed > MAX_NANOS || inwardLook <= .1) return 0;
        double before = previous.minus(plane).dot(normal);
        double now = eye.minus(plane).dot(normal);
        if (before <= 0 || before > RANGE || now >= MASK_DISTANCE || now < -RANGE
                || eye.minus(previous).lengthSquared() > 64) return 0;
        // Use the actual intersection, not the endpoint of a diagonal sweep. The mask is
        // still bounded by the panel in both lateral axes.
        Vec3 hit = now > 0 ? eye : PortalCrossing.crossingPoint(previous, eye, plane, normal);
        if (hit == null || !PortalCrossing.withinFace(hit,plane,normal,halfOpening)
                || !PortalCrossing.withinFace(eye,plane,normal,halfOpening)) return 0;
        return MASK_DISTANCE - now;
    }
}
