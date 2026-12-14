package com.terminaldetector.drmd.client.hud;

import java.util.Arrays;

/** Cockpit rings are fixed in scaled GUI pixels, including when rolling. */
final class HudRaster {
    @FunctionalInterface
    interface Fill { void draw(int x, int y, int endX, int endY, int color); }

    private static final int[][] CACHE = new int[33][];

    private HudRaster() {}

    // Translate the terrain and all impact markers by the same amount. Never
    // flatten individual peaks to fit the viewport or move the pilot marker.
    static int heightOffset(int ground) {
        return ground - Math.clamp(ground, -30, 30);
    }

    static void ring(Fill fill, int cx, int cy, int radius, int color) {
        if (radius <= 0) return;
        // Only the render thread draws the HUD. Bound the cache by the largest radar.
        int[] spans = radius < CACHE.length ? CACHE[radius] : null;
        if (spans == null) {
            spans = build(radius);
            if (radius < CACHE.length) CACHE[radius] = spans;
        }
        for (int i = 0; i < spans.length; i += 4)
            fill.draw(cx + spans[i], cy + spans[i+1], cx + spans[i+2], cy + spans[i+3], color);
    }

    private static int[] build(int radius) {
        int steps = Math.max(16, radius * 6);
        int[] spans = new int[steps * 4];
        int n = 0;
        for (int i = 0; i < steps; i++) {
            double angle = Math.PI * 2 * i / steps;
            int x = (int) Math.round(Math.cos(angle) * radius);
            int y = (int) Math.round(Math.sin(angle) * radius);
            // Only combine adjacent, disjoint pixels. A repeated sample
            // deliberately blends again in the translucent radar.
            if (n != 0) {
                if (spans[n-3] == y && spans[n-1] == y + 1) {
                    if (spans[n-2] == x) { spans[n-2]++; continue; }
                    if (spans[n-4] == x + 1) { spans[n-4]--; continue; }
                }
                if (spans[n-4] == x && spans[n-2] == x + 1) {
                    if (spans[n-1] == y) { spans[n-1]++; continue; }
                    if (spans[n-3] == y + 1) { spans[n-3]--; continue; }
                }
            }
            spans[n++] = x;
            spans[n++] = y;
            spans[n++] = x + 1;
            spans[n++] = y + 1;
        }
        return Arrays.copyOf(spans, n);
    }

    /** Clip on the major axis before stepping. Even a cliff spanning the entire
     * cubic world takes at most the panel height in iterations. The minor axis
     * uses the original Bresenham tie break, including when entering mid-line. */
    static void segment(Fill out, int x0, int y0, int x1, int y1, int color,
                        int left, int top, int width, int height) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        boolean steep = dy > dx;
        int start = steep ? y0 : x0, cross = steep ? x0 : y0;
        int along = (steep ? y1 : x1) < start ? -1 : 1;
        int across = (steep ? x1 : y1) < cross ? -1 : 1;
        int major = Math.max(dx, dy), minor = Math.min(dx, dy);
        int min = steep ? top : left, max = min + (steep ? height : width) - 1;
        int lo = steep ? left : top, hi = lo + (steep ? width : height);
        int first = Math.max(0, along > 0 ? min - start : start - max);
        int last = Math.min(major, along > 0 ? max - start : start - min);
        if (first > last) return;
        int begin = first, previous = cross;
        for (int i = first; i <= last; i++) {
            int offset = major == 0 ? 0 : (int) (((long)i * minor + (major - 1) / 2) / major);
            int current = cross + across * offset;
            if (i > first && current != previous) {
                if (previous >= lo && previous < hi)
                    span(out, steep, previous, start + along * begin, start + along * (i-1), color);
                begin = i;
            }
            previous = current;
        }
        if (previous >= lo && previous < hi)
            span(out, steep, previous, start + along * begin, start + along * last, color);
    }

    private static void span(Fill out, boolean steep, int cross, int a, int b, int color) {
        int low = Math.min(a,b), high = Math.max(a,b) + 1;
        if (steep) out.draw(cross, low, cross+1, high, color);
        else out.draw(low, cross, high, cross+1, color);
    }
}
