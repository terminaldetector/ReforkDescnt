package com.terminaldetector.drmd.world.layer;

import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.world.level.VerticalBounds;
import com.terminaldetector.drmd.world.planet.PlanetaryZones;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.Optional;

/**
 * Narrative layers of the world parallelepiped (Core · Surface · Orbit/Oblivion).
 *
 * <p>Edges ({@code yMin}) are thin teleport seams ({@link LayerBridge}); clients paint the
 * boundary and sky through hooks — not by building solid volumes. End/Nether stay optional
 * Immersive-Portals hops.
 */
public enum WorldLayer {
	/** Planetary core — Nether band + deep abyss. Aggressive bases, tangled mines. */
	CORE("Core", WorldLevels.WORLD_BOTTOM, WorldLevels.NETHER_CEILING, 0xFF662222),
	/** Underground End branch — hi-tech complexes beside abandoned mines. */
	DUNGEON("Dungeon", WorldLevels.NETHER_CEILING, WorldLevels.INDUSTRIAL_TOP, 0xFF445566),
	/** Surface ruins, labs, cities — periodically scorched by UFO / scanners. */
	SURFACE("Surface", WorldLevels.INDUSTRIAL_TOP, WorldLevels.SURFACE_TOP, 0xFF558844),
	/** Floating anomalies, inverted villages, stations. Medium hostility. */
	ORBIT("Orbit", WorldLevels.SURFACE_TOP, WorldLevels.ORBITAL_TOP, 0xFF4477AA),
	/** Oblivion End — giant hostile base, reactor laser, final boss. */
	OBLIVION("Oblivion", WorldLevels.ORBITAL_TOP, WorldLevels.WORLD_TOP, 0xFFAA66FF);

	public final String label;
	public final int yMin;
	public final int yMax;
	public final int hudColor;

	WorldLayer(String label, int yMin, int yMax, int hudColor) {
		this.label = label;
		this.yMin = yMin;
		this.yMax = yMax;
		this.hudColor = hudColor;
	}

	public int midY() {
		return (yMin + yMax) / 2;
	}

	/** Soft blend band thickness at layer edges (HL2-style fade zone). */
	public static final int BLEND = 12;

	public static WorldLayer at(double y) {
		int yi = MathHelper.floor(y);
		for (WorldLayer layer : values()) {
			if (yi >= layer.yMin && yi < layer.yMax) return layer;
		}
		return yi < WorldLevels.WORLD_BOTTOM ? CORE : OBLIVION;
	}

	public static WorldLayer at(World world, double y) {
		if (world.getRegistryKey() == World.END) return OBLIVION;
		if (world.getRegistryKey() == World.NETHER) return CORE;
		return at(y);
	}

    public record Display(String label, int color, boolean insideWorld, boolean hasTerrainBiome, String translationKey) {
        public Display(String label, int color, boolean insideWorld, boolean hasTerrainBiome) {
            this(label, color, insideWorld, hasTerrainBiome, null);
        }

        public Text title() {
            return translationKey == null ? Text.literal(label) : Text.translatable(translationKey);
        }
    }

    private static final java.util.Map<ArchonMoon.Layer, Display> ARCHON_LAYERS = java.util.Map.of(
            ArchonMoon.Layer.CRUST, lunarLayer("L1 · Crust", "crust"),
            ArchonMoon.Layer.LOGISTICS, lunarLayer("L2 · Logistics", "logistics"),
            ArchonMoon.Layer.INDUSTRY, lunarLayer("L3 · Industry", "industry"),
            ArchonMoon.Layer.RESEARCH, lunarLayer("L4 · Research", "research"),
            ArchonMoon.Layer.COMMAND, lunarLayer("L5 · Command", "command"),
            ArchonMoon.Layer.SHIELD, lunarLayer("L6 · Shield", "shield"),
            ArchonMoon.Layer.REACTOR, lunarLayer("L7 · Reactor", "reactor"));

    private static Display lunarLayer(String name, String key) {
        return new Display(name, 0xffc7cddd, true, true, "hud.drmd.archon." + key);
    }

    private static final Display MOON = new Display("Moon", 0xffc7cddd, true, true);
    private static final Display TRANSIT = new Display("Earth-Moon transit", 0xffa0ace0, true, false);
    private static final Display END_ORBIT = new Display("End orbit", PlanetaryZones.Zone.ORBIT.color, true, false);
    private static final Display UPPER_ATMOSPHERE =
            new Display("Upper atmosphere", PlanetaryZones.Zone.UPPER_ATMOSPHERE.color, true, false);

    private record DisplayLayout(int bottom, int top, int surface, Optional<PlanetaryZones.Layout> layout) {}
    private static volatile DisplayLayout lastDisplayLayout;

    public static Display display(World world,double y) {
        if (world.getRegistryKey().equals(World.OVERWORLD)) {
            return ContinuumAltitudeProfile.applies(world)
                    ? displayContinuum(world.getBottomY(), world.getTopY(), y)
                    : displayOverworld(world.getBottomY(), world.getTopY(), world.getSeaLevel(), y);
        }
        WorldLayer layer=at(world,y);
        return new Display(layer.label, layer.hudColor, true, true);
    }

    public static Display display(World world, Vec3d pos) {
        if (ContinuumAltitudeProfile.applies(world)) {
            int bottom = world.getBottomY(), top = world.getTopY();
            if (pos.y < ContinuumAltitudeProfile.MOON_BASE_Y) return displayContinuum(bottom, top, pos.y);
            var scale = PlanetScale.of(world);
            var moon = scale == null ? ContinuumAltitudeProfile.moonBounds(world) : scale.moonBounds();
            return displayContinuum(bottom, top, moon, pos, scale);
        }
        return display(world, pos.y);
    }

    static Display displayContinuum(int bottom, int top, ContinuumAltitudeProfile.MoonBounds moon, Vec3d pos) {
        return displayContinuum(bottom, top, moon, pos, null);
    }

    static Display displayContinuum(int bottom, int top, ContinuumAltitudeProfile.MoonBounds moon, Vec3d pos,
                                    PlanetScale scale) {
        if (VerticalBounds.contains(pos.y, bottom, top)
                && pos.y >= moon.minY() && pos.y < moon.maxY() && moon.containsColumn(pos.x, pos.z)) {
            if (scale != null) {
                return ARCHON_LAYERS.getOrDefault(scale.moonLayer(pos.x, pos.y, pos.z), TRANSIT);
            }
            if (moon.equals(ContinuumAltitudeProfile.moonBounds(true))) {
                return ARCHON_LAYERS.getOrDefault(ArchonMoon.layerAt(pos.x, pos.y, pos.z), TRANSIT);
            }
            return MOON;
        }
        return displayContinuum(bottom, top, pos.y);
    }

    private static Display displayContinuum(int bottom, int top, double y) {
        if (VerticalBounds.contains(y, bottom, top)) {
            double height = ContinuumAltitudeProfile.earthRelativeHeight(y);
            if (height >= ContinuumAltitudeProfile.MOON_FAR_START) return TRANSIT;
            if (height >= ContinuumAltitudeProfile.END_START) return END_ORBIT;
            if (height >= 256) return UPPER_ATMOSPHERE;
        }
        return displayOverworld(bottom, top, ContinuumAltitudeProfile.EARTH_REFERENCE_Y, y);
    }

    /** Shared with the actual HUD path; this never changes spawn/flight/layer-seam rules. */
    public static Display displayOverworld(int bottom,int top,int surfaceReference,double y) {
        if(!VerticalBounds.contains(y,bottom,top))
            return new Display("Outside world", 0xffffaa44, false, false);
        // The HUD reads this every frame. Cache immutable bands by their complete input.
        var cached = lastDisplayLayout;
        if (cached == null || cached.bottom() != bottom || cached.top() != top
                || cached.surface() != surfaceReference) {
            cached = new DisplayLayout(bottom, top, surfaceReference, PlanetaryZones.fit(bottom, top, surfaceReference));
            lastDisplayLayout = cached;
        }
        var layout = cached.layout();
        if (layout.isEmpty()) return new Display("Unmapped world", 0xffffaa44, true, true);
        var zone=layout.get().at(y).orElseThrow();
        return new Display(zone.label, zone.color, true, true);
    }

	public WorldLayer below() {
		int i = ordinal() - 1;
		return i < 0 ? this : values()[i];
	}

	public WorldLayer above() {
		int i = ordinal() + 1;
		return i >= values().length ? this : values()[i];
	}
}
