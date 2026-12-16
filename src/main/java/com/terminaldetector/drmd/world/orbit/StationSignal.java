package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.nbt.NbtCompound;

/**
 * Condition of the orbital dock, independent of whether the area is ticking,
 * the difficulty allows combat or anyone is in range. Never grants control.
 */
public enum StationSignal {
    UNKNOWN, ACTIVE, OFFLINE, CAPTURED, DESTROYED;

    public net.minecraft.text.Text label() {
        return net.minecraft.text.Text.translatable(switch (this) {
            case UNKNOWN -> "citadel.drmd.state.unknown";
            case ACTIVE -> "citadel.drmd.state.online";
            case OFFLINE -> "citadel.drmd.state.isolated";
            case CAPTURED -> "citadel.drmd.state.captured";
            case DESTROYED -> "citadel.drmd.state.destroyed";
        });
    }

    static StationSignal dock(BlockBodyEntity body) {
        if (body == null) return UNKNOWN;
        if (body.controlCore().bound()) return CAPTURED;
        return OrbitalStationLaser.intact(body) ? ACTIVE : OFFLINE;
    }

    static StationSignal gallery(BlockBodyEntity body) {
        if (body == null) return UNKNOWN;
        return OrbitalStationEngineering.powered(body) ? ACTIVE : OFFLINE;
    }

    /** The two bodies can unload independently. The weld and grid have their own persistent authority. */
    record Reading(StationSignal dock, StationSignal gallery) {
        static final Reading EMPTY = new Reading(UNKNOWN, UNKNOWN);

        Reading observe(StationSignal newDock, StationSignal newGallery) {
            if (newDock == UNKNOWN) newDock = dock;
            if (newGallery == UNKNOWN) newGallery = gallery;
            return newDock == dock && newGallery == gallery ? this : new Reading(newDock, newGallery);
        }

        StationSignal resolve(AsteroidOrbitRecord.Phase phase, boolean gridOnline, boolean welded) {
            return switch (phase) {
                case DESTROYED -> DESTROYED;
                case ORBITING -> gridOnline ? ACTIVE : OFFLINE;
                case PHYSICAL -> {
                    if (dock == CAPTURED) yield CAPTURED;
                    if (!gridOnline || !welded || dock == OFFLINE || gallery == OFFLINE) yield OFFLINE;
                    yield dock == ACTIVE && gallery == ACTIVE ? ACTIVE : UNKNOWN;
                }
            };
        }

        void write(NbtCompound tag) {
            if (dock != UNKNOWN) tag.putString("DockSignal", dock.name());
            if (gallery != UNKNOWN) tag.putString("GallerySignal", gallery.name());
        }

        static Reading read(NbtCompound tag) {
            return new Reading(readPart(tag.getString("DockSignal"), true),
                    readPart(tag.getString("GallerySignal"), false));
        }

        private static StationSignal readPart(String name, boolean dock) {
            return switch (name) {
                case "ACTIVE" -> ACTIVE;
                case "OFFLINE" -> OFFLINE;
                case "CAPTURED" -> dock ? CAPTURED : UNKNOWN;
                default -> UNKNOWN;
            };
        }
    }
}
