package com.terminaldetector.drmd.client.input;

import net.minecraft.world.GameMode;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.client.input.GameModeShortcut.Action.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class GameModeShortcutTest {
    private final GameModeShortcut press = new GameModeShortcut();

    @Test void tapCanFitInOneTickOrCoverSeveral() {
        assertEquals(SWAP, press.update(1, false, true, 0, 0));
        assertEquals(NONE, press.update(0, false, true, 0, 1));
        assertEquals(NONE, press.update(1, true, true, 0, 2));
        assertEquals(SWAP, press.update(0, false, true, 0, 120_000_000));
    }

    @Test void holdOpensOnceAndReleaseDoesNotAlsoSwap() {
        assertEquals(NONE, press.update(1, true, true, 0, 0));
        assertEquals(NONE, press.update(1, true, true, 0, 219_999_999));
        assertEquals(PICK, press.update(1, true, true, 0, 220_000_000));
        assertEquals(NONE, press.update(1, true, true, 0, 500_000_000));
        assertEquals(NONE, press.update(0, false, true, 0, 520_000_000));
        assertEquals(SWAP, press.update(1, false, true, 0, 560_000_000));
    }

    @Test void losingFocusOpeningChatAndDisconnectCancelThePress() {
        assertEquals(NONE, press.update(1, true, true, 0, 0));
        assertEquals(NONE, press.update(0, true, false, 0, 1));
        assertEquals(NONE, press.update(1, true, true, 0, 300_000_000));
        assertEquals(NONE, press.update(0, false, true, 0, 300_000_001));
        assertEquals(NONE, press.update(1, false, false, 0, 400_000_000));
        assertEquals(NONE, press.update(1, true, true, 0, 500_000_000));
        press.reset();
        assertEquals(NONE, press.update(0, false, true, 0, 600_000_000));
    }

    @Test void queuedNumberWinsOverTapAndHoldEvenOnLongFrames() {
        for (int number = 1; number <= 4; number++) {
            assertEquals(DIRECT, press.update(1, false, true, number, 0));
            assertEquals(NONE, press.update(1, true, true, 0, 10));
            assertEquals(DIRECT, press.update(3, true, true, number, 500_000_000));
            assertEquals(NONE, press.update(0, false, true, 0, 510_000_000));
        }
        assertEquals(NONE, press.update(1, true, false, 2, 600_000_000));
    }

    @Test void stalledFrameNeverTurnsARecognisedHoldIntoATap() {
        assertEquals(PICK, press.update(4, false, true, 0, 0));
        assertEquals(NONE, press.update(1, true, true, 0, 1));
        assertEquals(PICK, press.update(0, false, true, 0, 700_000_000));
    }

    @Test void serverHistoryWinsAndNewWorldStartsWithSurvivalCreativePair() {
        for (var current : GameMode.values()) {
            for (var previous : GameMode.values()) {
                if (current != previous)
                    assertEquals(previous, GameModeShortcut.target(current, previous));
            }
        }
        assertEquals(GameMode.CREATIVE, GameModeShortcut.target(GameMode.SURVIVAL, null));
        assertEquals(GameMode.SURVIVAL, GameModeShortcut.target(GameMode.CREATIVE, null));
        assertEquals(GameMode.SURVIVAL, GameModeShortcut.target(GameMode.CREATIVE, GameMode.CREATIVE));
    }
}
