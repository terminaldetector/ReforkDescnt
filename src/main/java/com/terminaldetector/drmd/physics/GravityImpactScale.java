package com.terminaldetector.drmd.physics;

/** Relative gameplay units. Small debris can chip a surface, never clear an entire wall. */
public record GravityImpactScale(float damage, float chip) {
    static final GravityImpactScale NONE = new GravityImpactScale(0, 0);

    public static GravityImpactScale of(double mass, double density, double closingSpeed) {
        if (!Double.isFinite(mass) || !Double.isFinite(density) || !Double.isFinite(closingSpeed)
                || mass <= 0 || density <= 0 || closingSpeed < 8) return NONE;
        double weight = Math.sqrt(Math.min(384, mass));
        double solid = Math.sqrt(Math.clamp(density, .1, 4));
        double speed = Math.min(90, closingSpeed);
        double score = weight * solid * (speed - 6) / 4;
        return new GravityImpactScale((float)Math.min(48, score), (float)Math.min(40, score * 1.6));
    }
}
