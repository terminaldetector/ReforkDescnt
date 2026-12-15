package com.terminaldetector.drmd.world.orbit;

import java.util.List;
import com.terminaldetector.drmd.world.orbit.HaloWorks.Part;
import static com.terminaldetector.drmd.world.orbit.HaloWorks.Skin.*;

/** The station occupies the positive X cardinal point. Its Earth-facing end is west.
 * Both the far mesh and the generator consume the same inclusive architectural parts.
 * The central sight line belongs exclusively to HaloCitadel. */
final class CitadelOptics {
    private CitadelOptics() {}
    static final int AXIS = 102;

    static void appendTo(List<Part> out) {
        // Enclose the end of the existing spine in a pair of stepped luminous galleries.
        collar(out,-77,-58,10,4,FRAME);
        collar(out,-79,-78,10,2,LIGHT);
        collar(out,-99,-91,15,5,COPPER);
        collar(out,-101,-100,15,3,TEAL);
        collar(out,-132,-124,18,4,FRAME);
        collar(out,-134,-133,18,2,LIGHT);
        collar(out,-165,-148,21,6,PLATE);
        collar(out,-168,-166,21,4,COPPER);
        collar(out,-178,-169,17,4,TEAL);
        collar(out,-182,-179,16,2,LIGHT);
        collar(out,-186,-183,18,3,FRAME);
        for (int s : new int[]{-1,1}) {
            int h=AXIS+s*9;
            out.add(new Part(-157,h-2,-3,-66,h+2,3,ICE));
            out.add(new Part(-157,AXIS-3,9*s-2,-66,AXIS+3,9*s+2,ICE));
            // Long dark profiles stand out against the planet. The two short
            // lights on each broken stripe give the silhouette a readable scale.
            out.add(new Part(-176,AXIS-4,14*s-1,-94,AXIS+4,14*s+1,FRAME));
            out.add(new Part(-190,AXIS-2,18*s-2,-151,AXIS+2,18*s+2,FRAME));
            out.add(new Part(-190,AXIS-1,18*s-1,-181,AXIS+1,18*s+1,LIGHT));
            for (int x=-142;x<=-102;x+=16) {
                out.add(new Part(x,AXIS-1,16*s,x+7,AXIS+1,16*s,AMBER));
                out.add(new Part(x,AXIS-1,17*s,x+1,AXIS+1,17*s,LIGHT));
            }
        }
    }

    private static void collar(List<Part> out,int start,int end,int radius,int depth,HaloWorks.Skin skin) {
        int r=radius, k=depth, flat=(r+1)/2;
        for (int sign:new int[]{-1,1}) {
            int lo=sign>0 ? r-k+1 : -r, hi=sign>0 ? r : -r+k-1;
            out.add(new Part(start,AXIS+lo,-flat,end,AXIS+hi,flat,skin));
            out.add(new Part(start,AXIS-flat,lo,end,AXIS+flat,hi,skin));
            for (int j=flat+1;j<r;j++) {
                int limit=r+flat-j;
                int min=sign>0 ? limit-k+1 : -limit, max=sign>0 ? limit : -limit+k-1;
                out.add(new Part(start,AXIS+min,j,end,AXIS+max,j,skin));
                out.add(new Part(start,AXIS+min,-j,end,AXIS+max,-j,skin));
            }
        }
    }
}
