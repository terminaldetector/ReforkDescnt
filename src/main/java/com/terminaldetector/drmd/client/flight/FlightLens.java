package com.terminaldetector.drmd.client.flight;

/** Exact integration of the two rate filters over a mouse sample. The input is
 * displacement, not a rate: splitting a frame must preserve the total turn. */
final class FlightLens {
    private static final double INPUT = 8;
    private double turn, angular;

    void clear() {
        turn = angular = 0;
    }

    double angle(double degrees, double seconds, boolean assisted) {
        if (!Double.isFinite(degrees) || !Double.isFinite(seconds)) {
            clear();
            return 0;
        }
        double dt = Math.clamp(seconds, .0001, .1);
        double body = assisted ? 5 : 2;
        double target = degrees / dt;
        double inputBlend = -Math.expm1(-INPUT * dt);
        double bodyBlend = -Math.expm1(-body * dt);
        double turnDelta = (target - turn) * inputBlend;
        double angularDelta = (target - angular) * bodyBlend
                + (turn - target) * body / (body - INPUT) * (bodyBlend - inputBlend);
        turn += turnDelta;
        angular += angularDelta;
        return degrees - turnDelta / INPUT - angularDelta / body;
    }

    static double rollBlend(double seconds) {
        return -Math.expm1(-5 * seconds);
    }

    static double rollAngle(double initial, double target, double seconds, double blend) {
        return target * seconds + (initial - target) * blend / 5;
    }
}
