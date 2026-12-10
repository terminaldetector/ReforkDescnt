package com.terminaldetector.drmd.world.layer;

import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.world.level.VerticalBounds;
import com.terminaldetector.drmd.world.planet.PlanetaryZones;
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

    public record Display(String label,int color,boolean insideWorld) {}

    private record DisplayLayout(int bottom, int top, int surface, Optional<PlanetaryZones.Layout> layout) {}
    private static volatile DisplayLayout lastDisplayLayout;

    public static Display display(World world,double y) {
        if (world.getRegistryKey().equals(World.OVERWORLD)) {
            if (ContinuumAltitudeProfile.applies(world)
                    && VerticalBounds.contains(y, world.getBottomY(), world.getTopY())) {
                var location = continuumDisplay(y - ContinuumAltitudeProfile.EARTH_REFERENCE_Y);
                if (location != null) return location;
            }
            return displayOverworld(world.getBottomY(),world.getTopY(),world.getSeaLevel(),y);
        }
        WorldLayer layer=at(world,y);
        return new Display(layer.label,layer.hudColor,true);
    }

    public static Display display(World world, Vec3d pos, double earthRelativeHeight) {
        if (ContinuumAltitudeProfile.applies(world)
                && VerticalBounds.contains(pos.y, world.getBottomY(), world.getTopY())) {
            if (pos.y >= ContinuumAltitudeProfile.MOON_BASE_Y && pos.y < ContinuumAltitudeProfile.MOON_MAX_Y
                    && ContinuumAltitudeProfile.containsMoonColumn(pos.x, pos.z))
                return new Display("Moon", 0xffc7cddd, true);
            var location = continuumDisplay(earthRelativeHeight);
            if (location != null) return location;
            int earthY = MathHelper.floor(pos.y - earthRelativeHeight);
            return displayOverworld(world.getBottomY(), world.getTopY(), earthY, pos.y);
        }
        return display(world, pos.y);
    }

    private static Display continuumDisplay(double earthRelativeHeight) {
        if (earthRelativeHeight >= ContinuumAltitudeProfile.MOON_FAR_START)
            return new Display("Earth-Moon transit", 0xffa0ace0, true);
        if (earthRelativeHeight >= ContinuumAltitudeProfile.END_START)
            return new Display("End orbit", PlanetaryZones.Zone.ORBIT.color, true);
        if (earthRelativeHeight >= 256)
            return new Display("Upper atmosphere", PlanetaryZones.Zone.UPPER_ATMOSPHERE.color, true);
        return null;
    }

    /** Shared with the actual HUD path; this never changes spawn/flight/layer-seam rules. */
    public static Display displayOverworld(int bottom,int top,int surfaceReference,double y) {
        if(!VerticalBounds.contains(y,bottom,top))
            return new Display("Outside world",0xffffaa44,false);
        // The HUD reads this every frame. Cache immutable bands by their complete input.
        var cached = lastDisplayLayout;
        if (cached == null || cached.bottom() != bottom || cached.top() != top
                || cached.surface() != surfaceReference) {
            cached = new DisplayLayout(bottom, top, surfaceReference, PlanetaryZones.fit(bottom, top, surfaceReference));
            lastDisplayLayout = cached;
        }
        var layout = cached.layout();
        if(layout.isEmpty())return new Display("Unmapped world",0xffffaa44,true);
        var zone=layout.get().at(y).orElseThrow();
        return new Display(zone.label,zone.color,true);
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
