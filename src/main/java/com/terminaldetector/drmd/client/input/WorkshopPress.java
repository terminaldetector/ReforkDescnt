package com.terminaldetector.drmd.client.input;

/** One workshop interaction per use binding edge, independent of held-use and OS key repeats. */
public final class WorkshopPress {
    public interface Binding {
        boolean drmd$takeWorkshopPress();
    }

    private boolean down;
    private boolean pending;

    public void setPressed(boolean pressed) {
        if (pressed && !down) pending = true;
        down = pressed;
        // A short tap can be released before the client's input queue is drained.
    }

    public boolean take() {
        if (!pending) return false;
        pending = false;
        return true;
    }
}
