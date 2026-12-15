package com.terminaldetector.drmd.world.contraption.boarding;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightWatchSectionTest {
    @Test void refreshesOnlyOnAuthoritativeSectionChanges() {
        var watched = ChunkSectionPos.from(new BlockPos(-1, 64, 16));
        assertFalse(BoardingConnection.changedSection(watched, new BlockPos(-16, 79, 31)));
        assertTrue(BoardingConnection.changedSection(watched, new BlockPos(0, 64, 16)));
        assertTrue(BoardingConnection.changedSection(watched, new BlockPos(-1, 64, 15)));
        assertTrue(BoardingConnection.changedSection(watched, new BlockPos(-1, 63, 16)));
    }

    @Test void keepsTheFullHeightWhenCrossingCubicSections() {
        var watched = ChunkSectionPos.from(new BlockPos(0, 523287, 0));
        assertFalse(BoardingConnection.changedSection(watched, new BlockPos(1, 523280, 1)));
        assertTrue(BoardingConnection.changedSection(watched, new BlockPos(1, 523279, 1)));
    }
}
