package com.terminaldetector.drmd.client.render;

/** Per-view smoothing in simulation ticks. Pause, duplicate mirror draws and FPS do not advance it. */
public final class SubspaceSkyState {
    private double previous = Double.NaN;
    private float phase;

    public float update(double tick, int target) {
        float goal = Math.clamp(target, 0, 100) / 100f;
        if (!Double.isFinite(previous) || tick < previous - 1 || tick - previous > 100) {
            phase = goal;
        } else {
            float step = (float)Math.clamp((tick - previous) / 60, 0, .05);
            phase += Math.clamp(goal - phase, -step, step);
        }
        previous = tick;
        return phase;
    }

    public void reset() { previous = Double.NaN; }

    public static boolean chamber(int x,int y,int z) {
        if (y < -2 || y > 2) return false;
        return ((x==7 || x==13) && z>=26 && z<=30) || (z==31 && x>=8 && x<=12);
    }

    // Smoothly fold the pattern around the three reflecting walls. No change to pilot pose.
    public static float fold(double x, double y, double z) {
        double dx=x-10.5, dy=y-.5, dz=z-28.5;
        double d=Math.sqrt(dx*dx+dy*dy+dz*dz);
        float k=(float)Math.clamp((11-d)/7, 0, 1);
        return k*k*(3-2*k);
    }
}
