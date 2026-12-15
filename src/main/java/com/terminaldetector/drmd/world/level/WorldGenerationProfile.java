package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.WorldPreset;

/** A versioned description of the world generator that was selected and saved in level.dat. */
public record WorldGenerationProfile(Preset preset, long seed, CubicAvailability.Backend backend,
                                     int bottomY, int topY, PlanetScale scale) {
    public static final int SCHEMA = 1;

    public enum Mode { VANILLA, UNGRAVITY }

    public enum Preset {
        VANILLA("vanilla_survival", "vanilla_overworld", Mode.VANILLA),
        UNGRAVITY_CUBIC_MOON("ungravity_cubic_moon", "ungravity_cubic_moon_overworld", Mode.UNGRAVITY),
        UNGRAVITY_CONTINUUM("ungravity_continuum", "ungravity_continuum_overworld", Mode.UNGRAVITY),
        VERTICAL_MEGACITY("vertical_megacity", "vertical_megacity_overworld", Mode.UNGRAVITY),
        ABYSS_COMPLEX("abyss_complex", "abyss_complex_overworld", Mode.UNGRAVITY),
        ORBITAL_RUINS("orbital_ruins", "orbital_ruins_overworld", Mode.UNGRAVITY),
        INFINITY_PSYCHEDELIC("infinity_psychedelic", "infinity_psychedelic_overworld", Mode.UNGRAVITY);

        private final RegistryKey<WorldPreset> key;
        private final RegistryKey<DimensionType> dimensionType;
        private final Mode mode;

        Preset(String id, String dimension, Mode mode) {
            key = RegistryKey.of(RegistryKeys.WORLD_PRESET, Identifier.of(DescentMod.MOD_ID, id));
            dimensionType = RegistryKey.of(RegistryKeys.DIMENSION_TYPE, Identifier.of(DescentMod.MOD_ID, dimension));
            this.mode = mode;
        }

        public RegistryKey<WorldPreset> key() { return key; }
        public RegistryKey<DimensionType> dimensionType() { return dimensionType; }
        public Mode mode() { return mode; }
        public boolean usesEngineeredTerrain() {
            return this == VERTICAL_MEGACITY || this == ABYSS_COMPLEX || this == ORBITAL_RUINS;
        }
    }

    public Mode mode() { return preset.mode(); }

    private static final Preset[] PRESETS=Preset.values();

    static Preset presetOf(net.minecraft.world.World world) {
        if (PlanetScale.of(world) != null) return Preset.UNGRAVITY_CONTINUUM;
        for (Preset preset : PRESETS) {
            if (world.getDimensionEntry().matchesKey(preset.dimensionType())) return preset;
        }
        return null;
    }

    public static boolean usesUngravityContent(ServerWorld world) {
        return usesUngravityContent((net.minecraft.world.World) world);
    }

    public static boolean usesUngravityContent(net.minecraft.world.World world) {
        Preset preset = presetOf(world);
        return preset != null && preset.mode() == Mode.UNGRAVITY;
    }

    /** Keys are generated from the saved dimension type even before a pilot joins. */
    public static String terrainKey(ServerWorld world, String hash) {
        if (world == null || !usesUngravityContent(world)) return hash;
        var type = world.getDimensionEntry().getKey().orElse(null);
        return type == null ? hash : hash + "_ug_" + type.getValue().getPath();
    }

    static WorldGenerationProfile readActual(ServerWorld overworld) {
        Preset preset = overworld == null ? null : presetOf(overworld);
        if (preset == null) return null;
        return new WorldGenerationProfile(preset, overworld.getSeed(), CubicAvailability.backend(overworld),
                overworld.getBottomY(), overworld.getTopY(), PlanetScale.of(overworld));
    }

    NbtCompound encode() {
        var nbt = new NbtCompound();
        nbt.putInt("SchemaVersion", SCHEMA);
        nbt.putString("Mode", mode().name());
        nbt.putString("Preset", preset.key().getValue().toString());
        nbt.putLong("WorldSeed", seed);
        nbt.putString("Backend", backend.name());
        nbt.putInt("BottomY", bottomY);
        nbt.putInt("TopY", topY);
        nbt.putString("GeometryProfile", mode() == Mode.VANILLA ? "vanilla" : "hybrid");
        nbt.putString("PlanetaryLayout", preset.key().getValue().toString());
        boolean cube = scale != null || preset == Preset.UNGRAVITY_CUBIC_MOON || (preset.usesEngineeredTerrain()
                && topY >= ContinuumAltitudeProfile.MOON_CUBE_MAX_Y);
        boolean continuum = preset == Preset.UNGRAVITY_CONTINUUM || preset.usesEngineeredTerrain() || cube;
        nbt.putInt("WorldgenVersion", cube ? 4 : continuum ? 2 : 1);
        if (continuum) {
            var moon = scale == null ? ContinuumAltitudeProfile.moonBounds(cube) : scale.moonBounds();
            if (scale != null) {
                nbt.putString("ScalePreset", scale.name());
                nbt.putString("PlanetaryLayout", scale.key().getValue().toString());
                nbt.putInt("WorldgenVersion", PlanetScale.GENERATOR_VERSION);
                nbt.putInt("ContentVersion", PlanetScale.CONTENT_VERSION);
                nbt.putInt("EarthDiameter", scale.earthDiameter());
                nbt.putInt("EarthCenterY", scale.earthCenterY());
                nbt.putInt("MoonEdge", scale.moonEdge());
                var transfer=LunarTransferRoute.of(scale);
                int[] decks=new int[LunarTransferRoute.STATIONS];
                for (int i=0; i<decks.length; i++) decks[i]=transfer.deck(i);
                nbt.putIntArray("OrbitalDeckY",decks);
                nbt.putInt("LunarCargoX",LunarTransferRoute.CARGO_X);
            }
            nbt.putInt("EarthReferenceY", ContinuumAltitudeProfile.EARTH_REFERENCE_Y);
            nbt.putInt("MoonAnchorX", ContinuumAltitudeProfile.MOON_LANDING_X);
            nbt.putInt("MoonAnchorZ", ContinuumAltitudeProfile.MOON_LANDING_Z);
            nbt.putInt("MoonBaseY", moon.minY());
            nbt.putInt("MoonReferenceSurfaceY", moon.surfaceY());
            if (cube) {
                nbt.putInt("MoonTopY", moon.maxY());
                nbt.putInt("MoonMinX", moon.minX());
                nbt.putInt("MoonMaxX", moon.maxX());
                nbt.putInt("MoonMinZ", moon.minZ());
                nbt.putInt("MoonMaxZ", moon.maxZ());
            }
        }
        return nbt;
    }
}
