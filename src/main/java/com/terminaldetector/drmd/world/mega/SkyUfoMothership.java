package com.terminaldetector.drmd.world.mega;

/** Four identical open-bottom service bays share the original saucer's deck and attitude frame. */
public final class SkyUfoMothership {
    public static final int HALF_SPAN = 15, BAY_X = 13, BAY_Z = 7, BAY_Y = 1;
    public static final int CAPACITY = 192, SERVICE_INTERVAL = 10, MAX_REPAIR = 4;

    private SkyUfoMothership() {}

    public enum Part { ARM, PLATE, TRIM, LIGHT, DOCK, FIN }

    /** Additive wing geometry. The central corridor, cameras, pedestal, deck and mounts stay intact. */
    public static Part classify(int x, int y, int z) {
        int a = Math.abs(x), b = Math.abs(z);
        if (a < 8 || a > HALF_SPAN || b < 4 || b > 10) return null;
        if (a < 11) return (y == 0 || y == 1) && b <= 7 ? Part.ARM : null;
        if (y == BAY_Y) {
            if (a == BAY_X && b == BAY_Z) return Part.DOCK;
            if (b == 4 || b == 10) return a == 13 ? Part.LIGHT : Part.TRIM;
            return a == 15 ? Part.TRIM : Part.PLATE;
        }
        if (a == 11 || a == 15) {
            if (y == 0) return b == 7 ? Part.LIGHT : Part.ARM;
            if (y == -1 && (b == 4 || b == 10)) return Part.LIGHT;
            if (a == 15 && y >= 2 && y <= 4 && b >= 3 + y && b <= 9)
                return b == 3 + y ? Part.TRIM : Part.FIN;
        }
        return null;
    }

    /** A damaged escort finishes its current repair before resuming patrol. */
    public static boolean returnToBay(boolean returning, int stock, boolean moduleDamage, float health, float maximum) {
        return stock > 0 && health > 0 && (moduleDamage || health < maximum * (returning ? 1f : .60f));
    }
}
