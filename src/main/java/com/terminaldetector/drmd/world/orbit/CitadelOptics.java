package com.terminaldetector.drmd.world.orbit;

import java.util.List;
import com.terminaldetector.drmd.world.orbit.HaloWorks.Part;
import static com.terminaldetector.drmd.world.orbit.HaloWorks.Skin.*;

/** Crown of the inward-facing spindle. Local height always points towards Earth.
 * The centre line is owned by HaloCitadel, including the breakable feed in the tower. */
final class CitadelOptics {
    private CitadelOptics() {}
    static final int AXIS = 102;
    static final int LENS = 210;

    static void appendTo(List<Part> out) {
        collar(out,205,208,24,7,FRAME);
        collar(out,209,210,24,3,COPPER);
        collar(out,211,212,22,3,LIGHT);
        collar(out,219,221,19,5,TEAL);
        collar(out,228,230,16,4,FRAME);
        collar(out,231,232,16,2,LIGHT);
        collar(out,241,247,13,5,PLATE);
        collar(out,248,250,13,3,COPPER);
        collar(out,251,252,11,3,TEAL);
        collar(out,253,254,11,2,LIGHT);
        for (int sign : new int[]{-1,1}) {
            int a=sign*9;
            out.add(new Part(a-2,205,-2,a+2,243,2,ICE));
            out.add(new Part(-2,205,a-2,2,243,a+2,ICE));
            int b=sign*14;
            out.add(new Part(b-1,205,-3,b+1,246,3,FRAME));
            out.add(new Part(-3,205,b-1,3,246,b+1,FRAME));
            for (int h=214; h<=238; h+=8) {
                out.add(new Part(b-2,h,-3,b+2,h+3,3,AMBER));
                out.add(new Part(-3,h,b-2,3,h+1,b+2,LIGHT));
            }
        }
    }

    private static void collar(List<Part> out,int start,int end,int radius,int depth,HaloWorks.Skin skin) {
        int r=radius, k=depth, flat=(r+1)/2;
        for (int sign:new int[]{-1,1}) {
            int lo=sign>0 ? r-k+1 : -r, hi=sign>0 ? r : -r+k-1;
            out.add(new Part(lo,start,-flat,hi,end,flat,skin));
            out.add(new Part(-flat,start,lo,flat,end,hi,skin));
            for (int j=flat+1;j<r;j++) {
                int limit=r+flat-j;
                int min=sign>0 ? limit-k+1 : -limit, max=sign>0 ? limit : -limit+k-1;
                out.add(new Part(min,start,j,max,end,j,skin));
                out.add(new Part(min,start,-j,max,end,-j,skin));
            }
        }
    }
}
