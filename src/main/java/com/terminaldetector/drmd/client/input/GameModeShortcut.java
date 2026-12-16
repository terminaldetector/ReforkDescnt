package com.terminaldetector.drmd.client.input;

import net.minecraft.world.GameMode;

/** One action per physical press, even when a frame contains both edges or an OS repeat. */
public final class GameModeShortcut {
    public enum Action { NONE, SWAP, PICK, DIRECT }
    private static final long HOLD_NS = 220_000_000L;
    private long started;
    private boolean pending;
    private boolean waitForRelease;

    public void reset() {
        pending = waitForRelease = false;
    }

    public Action update(int clicks, boolean down, boolean inGame, int number, long now) {
        if (!inGame || waitForRelease) {
            pending = false;
            waitForRelease = down;
            return Action.NONE;
        }
        // A number can arrive before the first tick that would display the picker.
        if (number >= 1 && number <= 4) {
            pending = false;
            waitForRelease = down;
            return Action.DIRECT;
        }
        if (!pending && clicks > 0) {
            pending = true;
            started = now;
        }
        if (!pending) return Action.NONE;
        // A stalled frame may deliver repeats and key-up together. Show a picker
        // that requires explicit confirmation instead of switching to the wrong mode.
        boolean held = clicks > 1 || now - started >= HOLD_NS;
        if (down && !held) return Action.NONE;
        pending = false;
        waitForRelease = down;
        return held ? Action.PICK : Action.SWAP;
    }

    public static GameMode target(GameMode current, GameMode previous) {
        if (previous != null && previous != current) return previous;
        return current == GameMode.CREATIVE ? GameMode.SURVIVAL : GameMode.CREATIVE;
    }
}
