package com.terminaldetector.drmd.world.store;

import java.util.function.LongPredicate;

/**
 * The surveyed Earth patch stays at the ingress site when the pilot leaves for the Moon.
 * Only measured level-zero cells can describe it. A parent peak cannot fill unknown ground.
 */
public final class EarthSurfaceWindow {
    public static final int RADIUS = 1024;
    public static final int FADE_START = 384;
    private static final int MIN = SectionKey.sectionOf(-RADIUS, 0);
    private static final int END = SectionKey.sectionOf(RADIUS - 1, 0) + 1;
    private static final int SIDE = END - MIN;
    private int cursor;

    public static boolean contains(long key) {
        return SectionKey.level(key) == 0 && SectionKey.isColumn(key)
                && SectionKey.sectionX(key) >= MIN && SectionKey.sectionX(key) < END
                && SectionKey.sectionZ(key) >= MIN && SectionKey.sectionZ(key) < END;
    }

    /** Rotate to prevent edits in one corner from starving later tiles. Unsent keys cost no packets. */
    int send(int budget, LongPredicate trySend) {
        int sent = 0;
        for (int i = 0; i < SIDE * SIDE && sent < budget; i++) {
            long key = SectionKey.of(0, MIN + cursor % SIDE, MIN + cursor / SIDE);
            cursor = (cursor + 1) % (SIDE * SIDE);
            if (trySend.test(key)) sent++;
        }
        return sent;
    }
}
