package com.terminaldetector.drmd.world.level;

import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.WorldPreset;
import java.util.Locale;

/**
 * The dimension type is part of level.dat and is synced before a client sees chunks.
 * No global "selected scale", seed bit packing or client-side guessing.
 * North-pole datum and centre convention adapted from Cubism CubePlanetMath (MIT).
 */
public enum PlanetScale {
    LIGHT(64_000, 17_500), MEDIUM(128_000, 35_000),
    REALISM(256_000, 70_000), EXTREME(512_000, 140_000);

    public static final int GENERATOR_VERSION = 7;
    public static final int CONTENT_VERSION = 5;
    private static final PlanetScale[] ALL = values();
    private final int diameter;
    private final int edge;
    private final String id;
    private final RegistryKey<WorldPreset> key;
    private final RegistryKey<DimensionType> dimension;
    private final ContinuumAltitudeProfile.MoonBounds moon;

    PlanetScale(int diameter, int edge) {
        this.diameter = diameter;
        this.edge = edge;
        id = name().toLowerCase(Locale.ROOT);
        key = RegistryKey.of(RegistryKeys.WORLD_PRESET, Identifier.of("drmd", "continuum_" + id));
        dimension = RegistryKey.of(RegistryKeys.DIMENSION_TYPE, Identifier.of("drmd", "continuum_" + id + "_overworld"));
        int x = ArchonMoon.CENTER_X, z = ArchonMoon.CENTER_Z, r = edge / 2;
        moon = new ContinuumAltitudeProfile.MoonBounds(x-r, ContinuumAltitudeProfile.MOON_BASE_Y, z-r,
                x+r, moonTopY(), z+r, moonTopY()-1);
    }

    public String id() { return id; }
    public RegistryKey<WorldPreset> key() { return key; }
    public RegistryKey<DimensionType> dimensionType() { return dimension; }
    public int earthDiameter() { return diameter; }
    public int earthRadius() { return diameter / 2; }
    public int earthCenterY() { return 64 - earthRadius(); }
    public int minY() { return -diameter; }
    public int moonEdge() { return edge; }
    public int moonTopY() { return ContinuumAltitudeProfile.MOON_BASE_Y + edge; }
    public int moonCenterY() { return ContinuumAltitudeProfile.MOON_BASE_Y + edge / 2; }
    public ContinuumAltitudeProfile.MoonBounds moonBounds() { return moon; }

    /** Signed geological depth. Galleries and player edits do not change the datum. */
    public double depth(double x, double y, double z) {
        double dy = y - earthCenterY();
        return earthRadius() - Math.sqrt(x*x + dy*dy + z*z);
    }

    public double moonDepth(double x, double y, double z) {
        return edge * .5 - Math.max(Math.abs(y - moonCenterY()),
                Math.max(Math.abs(x - ArchonMoon.CENTER_X), Math.abs(z - ArchonMoon.CENTER_Z)));
    }

    public ArchonMoon.Layer moonLayer(double x, double y, double z) {
        double factor = (double) ContinuumAltitudeProfile.MOON_CUBE_EDGE / edge;
        return ArchonMoon.layerAt(ArchonMoon.CENTER_X + (x-ArchonMoon.CENTER_X)*factor,
                ArchonMoon.CENTER_Y + (y-moonCenterY())*factor,
                ArchonMoon.CENTER_Z + (z-ArchonMoon.CENTER_Z)*factor, moonDepth(x,y,z)*factor);
    }

    public static PlanetScale of(World world) {
        if (world == null || !world.getRegistryKey().equals(World.OVERWORLD)) return null;
        var type = world.getDimensionEntry();
        for (var scale : ALL) if (type.matchesKey(scale.dimension)) return scale;
        return null;
    }
}
