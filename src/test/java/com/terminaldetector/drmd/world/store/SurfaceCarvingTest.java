package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.client.planet.PlanetClientState;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceCarvingTest {
    @Test void topDependsOnHighestOccupiedLayerRatherThanRemovedCount() {
        assertEquals(0, SurfaceIngest.missingLayers(Long.MIN_VALUE));
        assertEquals(0, SurfaceIngest.missingLayers(1L << 48));
        assertEquals(1, SurfaceIngest.missingLayers(1L << 47));
        assertEquals(2, SurfaceIngest.missingLayers(1L << 31));
        assertEquals(3, SurfaceIngest.missingLayers(1));
        assertEquals(0, SurfaceIngest.missingLayers(0));
    }

    @Test void pendingCarvedTagIsObservedWithoutMaterialisingOrChangingIt() {
        var tag = new NbtCompound();
        tag.putString("id", "drmd:carved");
        tag.putLong("mask", 0xffff_ffffL);
        assertEquals(2, SurfaceIngest.pendingDrop(tag));
        var receipt = new NbtCompound();
        receipt.putInt("schema", 1);
        receipt.putLong("operation", 9);
        receipt.putLong("revision", 4);
        tag.put("hyRender", receipt);
        var original = tag.copy();
        assertEquals(2, SurfaceIngest.pendingDrop(tag));
        assertEquals(original, tag);
        receipt.putInt("schema", 99);
        assertEquals(0, SurfaceIngest.pendingDrop(tag));
        tag.putString("id", "DUMMY");
        tag.remove("hyRender");
        assertEquals(0, SurfaceIngest.pendingDrop(tag));
    }

    @Test void fractionalTilesRoundTripAndRevertToOriginalFormatAfterRepair() {
        var tile = new SurfaceSection();
        for (int i = 0; i < 4; i++) tile.set(i, 31, -12, 0xabcdee + i);
        byte[] integral = tile.toBytes();
        assertEquals(SurfaceSection.byteSize(), integral.length);
        for (int i = 0; i < 4; i++) tile.set(i, 31, -12, 0xabcdee + i, i);
        byte[] carved = tile.toBytes();
        assertEquals(integral.length + SurfaceSection.AREA / 4, carved.length);
        assertNull(SurfaceSection.fromBytes(Arrays.copyOf(carved, integral.length)));
        var roundTrip = SurfaceSection.fromBytes(carved);
        assertTrue(tile.sameData(roundTrip));
        for (int i = 0; i < 4; i++) {
            assertEquals(-12 - i / 4f, roundTrip.surfaceY(i, 31));
            assertEquals(0xabcdee + i, roundTrip.colour(i, 31));
            roundTrip.set(i, 31, -12, 0xabcdee + i);
        }
        assertArrayEquals(integral, roundTrip.toBytes());
        carved[integral.length] = 1;
        assertNull(SurfaceSection.fromBytes(carved), "an unobserved cell cannot have a trim");
    }

    @Test void topAndTintTravelTogetherThroughAllLevelsAndWithdrawalClearsTheOldPeak() {
        var disk = new CompressedSectionStorage(new MemorySectionStorage());
        var store = new SurfaceStore(disk);
        store.set(-32, -1, 97, 0x111111, 2);
        store.set(-1, -1, 97, 0x222222, 1);
        while (store.rebuildDirty(4) > 0) { }
        store.flush();
        var reopened = new SurfaceStore(disk);
        for (int level = 0; level <= SectionKey.MAX_LEVEL; level++) {
            assertEquals(96.75f, reopened.surfaceY(-1, -1, level));
            assertEquals(0x222222, reopened.colourAt(-1, -1, level));
        }
        assertFalse(reopened.forgetAffectedPeak(-1, -1, 95));
        assertTrue(reopened.forgetAffectedPeak(-1, -1, 96));
        while (reopened.rebuildDirty(4) > 0) { }
        assertEquals(SurfaceSection.NO_HEIGHT, reopened.surfaceY(-1, -1, 0));
        for (int level = 1; level <= SectionKey.MAX_LEVEL; level++) {
            assertEquals(96.5f, reopened.surfaceY(-1, -1, level));
            assertEquals(0x111111, reopened.colourAt(-1, -1, level));
        }
    }

    @Test void identicalRgbAndBlockHeightStillInvalidateBothRenderersOnLayerLoss() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            var section = new SurfaceSection();
            long key = SectionKey.of(0, -1, -1);
            section.set(31, 31, 101, 0xaabbcc);
            state.acceptSection(key, section.toBytes());
            int horizon = state.observationRevision();
            long planet = state.earthRevision();
            section.set(31, 31, 101, 0xaabbcc, 1);
            state.acceptSection(key, section.toBytes());
            state.acceptSection(key, section.toBytes());
            assertEquals(horizon + 1, state.observationRevision());
            assertEquals(planet + 1, state.earthRevision());
            assertEquals(100.75f, state.observedSurfaceY(-1, -1, 0));
        } finally {
            state.clear();
        }
    }
}
