package com.terminaldetector.drmd.hyrender.core;

/**
 * Gameplay units relative to one solid block of stone. Mass, cutting resistance,
 * the smallest bonded face (in sixteenths), contact response and heat capacity
 * are independent. An iron chassis keeps its historical nominal mass.
 * The Minecraft adapter decides which blocks can own a transferable cut.
 */
public enum RigidMaterial {
    DEFAULT (1,     1,    2, .65, 0,   1,    40, Fracture.STONE),
    MASONRY (1,     1,    2, .65, 0,   1,    40, Fracture.STONE),
    CONCRETE(1.125, 1.25, 1, .76, .05, 1.15, 40, Fracture.AGGREGATE),
    TIMBER  (.375,  .75,  3, .47, .17, .75,  32, Fracture.SPLINTER),
    LOG     (.5,    .90,  3, .55, .12, .85,  32, Fracture.SPLINTER),
    SOIL    (.625,  .68,  5, .86, 0,   .7,   25, Fracture.CRUMBLE),
    ICE     (.5,    .56,  4, .05, .04, .45,  16, Fracture.CLEAVE),
    GLASS   (.5,    .48,  6, .29, .02, .95,  28, Fracture.SHARD),
    METAL   (1,     1.6,  1, .38, .09, 1.4,  22, Fracture.DENT);

    public enum Fracture { STONE, AGGREGATE, SPLINTER, CRUMBLE, CLEAVE, SHARD, DENT }

    public static final int MASS_VERSION = 2;
    private final double density, resistance, friction, restitution, thermalScale;
    private final int seamPatches, coolingTicks;
    private final Fracture fracture;

    RigidMaterial(double density, double resistance, int seamPatches, double friction, double restitution,
                  double thermalScale, int coolingTicks, Fracture fracture) {
        this.density = density;
        this.resistance = resistance;
        this.seamPatches = seamPatches;
        this.friction = friction;
        this.restitution = restitution;
        this.thermalScale = thermalScale;
        this.coolingTicks = coolingTicks;
        this.fracture = fracture;
    }

    public double density() { return density; }
    public double densityAt(int version) {
        if (version < 1) return 1;
        if (version == 1 && this != TIMBER && this != CONCRETE) return 1;
        return density;
    }
    public double resistance() { return resistance; }
    public float thermalHardness(float hardness) { return (float)(hardness * thermalScale); }
    public int coolingTicks() { return coolingTicks; }
    public Fracture fracture() { return fracture; }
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
