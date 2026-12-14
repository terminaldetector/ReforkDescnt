package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SurfaceRelief;

/** Matching inset samples and straight outer edges for both ground and orbital meshes. */
public final class SurveyPatch {
    public static final int MAX_DETAILED = 2048;
    static final int DETAIL_COST = 9 - 1;
    static final int FAN_COST = 4 - 1;
    private static final double[] STEPS = {0, .25, .75, 1};
    private SurveyPatch() {}

    public static int offset(int cell, int i) {
        return (int)(cell * STEPS[i]);
    }

    /** A measured peak higher than all four shared corners would vanish from
     * a single quad. Keep quarter-block precision at L0, scaling with pitch. */
    public static boolean summit(double peak,double nw,double ne,double se,double sw,int pitch) {
        return peak - Math.max(Math.max(nw,ne),Math.max(se,sw)) >= pitch / 64.0;
    }

    /** Only the centre is a new measurement. Keep the four shared edges linear. */
    public static void fan(double[] y,double nw,double ne,double se,double sw,double centre) {
        fan(y,nw,ne,se,sw,centre,.5,.5);
    }

    static void fan(double[] y,double nw,double ne,double se,double sw,double centre,double u,double v) {
        y[0]=nw; y[1]=nw+(ne-nw)*u; y[2]=ne;
        y[3]=nw+(sw-nw)*v; y[4]=centre; y[5]=ne+(se-ne)*v;
        y[6]=sw; y[7]=sw+(se-sw)*u; y[8]=se;
    }

    /** Four inner points are the measured centres of the four quadrants. */
    public static void fill(double[] y, double nw, double ne, double se, double sw,
                            float mean, long profile, boolean keepChildren) {
        double peak = mean + SurfaceRelief.mean(profile);
        for (int i=0;i<4;i++) {
            double t = STEPS[i];
            y[i] = nw + (ne-nw)*t;
            y[12+i] = sw + (se-sw)*t;
            y[4*i] = nw + (sw-nw)*t;
            y[4*i+3] = ne + (se-ne)*t;
            if (!keepChildren) y[5+(i&1)+4*(i>>1)] = peak - SurfaceRelief.units(profile,i)/256.0;
        }
    }

    public static int colour(int rgb, long profile, int col, int row) {
        int north = (row >> 1) * 2, south = ((row + 1) >> 1) * 2;
        int left = col >> 1, right = (col + 1) >> 1;
        float loss = (SurfaceRelief.units(profile, north + left) + SurfaceRelief.units(profile, north + right)
                + SurfaceRelief.units(profile, south + left) + SurfaceRelief.units(profile, south + right)) * .25f;
        return SurfaceRelief.shade(rgb,loss);
    }
}
