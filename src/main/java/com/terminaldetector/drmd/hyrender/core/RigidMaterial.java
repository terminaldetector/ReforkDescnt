package com.terminaldetector.drmd.hyrender.core;

/**
 * Relative units for inert, solid construction. One whole stone block has mass 1.
 * The minimum joint is expressed in sixteenths of the original support footprint.
 * A dissimilar material uses the mixed-joint rule regardless of the query direction.
 * DEFAULT preserves legacy masses and is never an admission to partial ownership.
 */
public enum RigidMaterial {
    DEFAULT(1, 1, 2, .65, 0),
    MASONRY(1, 1, 2, .65, 0),
    CONCRETE(1.125, 1.25, 1, .76, .05),
    TIMBER(.375, .75, 3, .47, .17);

    private final double density;
    private final double resistance;
    private final int seamPatches;
    private final double friction;
    private final double restitution;

    RigidMaterial(double density, double resistance, int seamPatches, double friction, double restitution) {
        this.density = density;
        this.resistance = resistance;
        this.seamPatches = seamPatches;
        this.friction = friction;
        this.restitution = restitution;
    }

    public double density() { return density; }
    public double resistance() { return resistance; }
    public double frictionAgainst(RigidMaterial other) {
        return Math.sqrt(friction * other.friction);
    }
    public double restitutionAgainst(RigidMaterial other) {
        return (restitution + other.restitution) * .5;
    }
    public double minimumContact(boolean sameMaterial) {
        return (sameMaterial ? seamPatches : 4) / 16.0;
    }
}
