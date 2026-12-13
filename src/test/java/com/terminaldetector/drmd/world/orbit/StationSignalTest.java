package com.terminaldetector.drmd.world.orbit;

import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.orbit.AsteroidOrbitRecord.Phase.*;
import static com.terminaldetector.drmd.world.orbit.StationSignal.*;
import static org.junit.jupiter.api.Assertions.*;

class StationSignalTest {
    @Test void untouchedCatalogueUsesGridUntilTheRealDockTakesOver() {
        var state = Reading.EMPTY;
        assertEquals(ACTIVE, state.resolve(ORBITING, true, false));
        assertEquals(OFFLINE, state.resolve(ORBITING, false, false));
        assertEquals(UNKNOWN, state.resolve(PHYSICAL, true, true));
        assertEquals(UNKNOWN, state.observe(ACTIVE, UNKNOWN).resolve(PHYSICAL, true, true));
        assertEquals(ACTIVE, state.observe(ACTIVE, ACTIVE).resolve(PHYSICAL, true, true));
    }

    @Test void independentUnloadsAndReloadPreservePowerLossAndAllowRepairs() {
        var working = Reading.EMPTY.observe(ACTIVE, ACTIVE);
        assertSame(working, working.observe(UNKNOWN, UNKNOWN));
        assertSame(working, working.observe(ACTIVE, UNKNOWN));
        var cut = working.observe(UNKNOWN, OFFLINE);
        var tag = new NbtCompound();
        cut.write(tag);
        var loaded = Reading.read(tag);
        assertEquals(cut, loaded);
        assertEquals(OFFLINE, loaded.resolve(PHYSICAL, true, true));
        assertEquals(OFFLINE, loaded.observe(OFFLINE, ACTIVE).resolve(PHYSICAL, true, true));
        var repaired = loaded.observe(UNKNOWN, ACTIVE);
        assertEquals(ACTIVE, repaired.resolve(PHYSICAL, true, true));
        assertEquals(OFFLINE, repaired.resolve(PHYSICAL, true, false));
        assertEquals(OFFLINE, repaired.resolve(PHYSICAL, false, true));
    }

    @Test void captureIsAPastObservationAndLiveDockCanReleaseIt() {
        var taken = Reading.EMPTY.observe(CAPTURED, ACTIVE);
        var tag = new NbtCompound();
        taken.write(tag);
        var loaded = Reading.read(tag);
        assertEquals(CAPTURED, loaded.resolve(PHYSICAL, true, true));
        assertEquals(CAPTURED, loaded.resolve(PHYSICAL, false, false));
        assertEquals(StationSignal.DESTROYED, loaded.resolve(AsteroidOrbitRecord.Phase.DESTROYED, true, true));
        assertEquals(ACTIVE, loaded.observe(ACTIVE, UNKNOWN).resolve(PHYSICAL, true, true));
        assertEquals(OFFLINE, loaded.observe(OFFLINE, UNKNOWN).resolve(PHYSICAL, true, true));
    }

    @Test void missingAndInvalidObservationsDoNotInventOutcomes() {
        var tag = new NbtCompound();
        Reading.EMPTY.write(tag);
        assertTrue(tag.getKeys().isEmpty());
        assertEquals(Reading.EMPTY, Reading.read(tag));
        tag.putString("DockSignal", "DESTROYED");
        tag.putString("GallerySignal", "CAPTURED");
        assertEquals(Reading.EMPTY, Reading.read(tag));
        tag.putString("DockSignal", "OFFLINE");
        assertEquals(OFFLINE, Reading.read(tag).resolve(PHYSICAL, true, true));
    }
}
