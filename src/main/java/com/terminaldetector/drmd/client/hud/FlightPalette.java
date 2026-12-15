package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.config.DescentConfig;

/** One RGB choice per semantic role. Derived colours are shared by the glass and 3D optics. */
public record FlightPalette(int primary, int secondary, int text, int alert, int muted,
                            int dimAlert, int highlight, int background, int track) {
    private static final int[][] PRESETS = {
            {0xffb25a, 0x65e5ff, 0xecf6ff, 0xff735f},
            {0x67ffc3, 0xb5f06a, 0xe4fff2, 0xff9578},
            {0xde9bff, 0x64efff, 0xf9ebff, 0xff617d},
            {0x79c5ff, 0x75ffef, 0xf3faff, 0xff9866},
            {0xff9655, 0xffdf78, 0xffefe0, 0xff5a57},
            {0xffed34, 0x52e4ff, 0xffffff, 0xff779a}
    };

    public static int presetCount() { return PRESETS.length; }
    public static String presetKey(int index) { return "hud.drmd.palette." + index; }
    public static int preset(int index, int channel) { return PRESETS[index][channel]; }

    private static FlightPalette current;

    public static FlightPalette current() {
        int p = DescentConfig.hudPrimary | 0xff000000;
        int s = DescentConfig.hudSecondary | 0xff000000;
        int t = DescentConfig.hudText | 0xff000000;
        int a = DescentConfig.hudAlert | 0xff000000;
        if (current == null || current.primary != p || current.secondary != s || current.text != t || current.alert != a)
            current = of(p, s, t, a);
        return current;
    }

    public static FlightPalette of(int primary, int secondary, int text, int alert) {
        return new FlightPalette(primary | 0xff000000, secondary | 0xff000000, text | 0xff000000, alert | 0xff000000,
                mix(text, 0x233346, .33f), mix(alert, 0x0c101c, .46f), mix(primary, 0xfffbec, .48f),
                alpha(mix(0x040914, secondary, .055f), 0xbc), alpha(mix(0x253143, secondary, .21f), 0xaa));
    }

    public static int alpha(int color, int opacity) {
        return color & 0xffffff | opacity << 24;
    }

    private static int mix(int a, int b, float fraction) {
        int rgb = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int v = a >>> shift & 255, w = b >>> shift & 255;
            rgb |= Math.round(v + fraction * (w-v)) << shift;
        }
        return rgb;
    }
}
