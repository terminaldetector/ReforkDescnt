package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Neighbourhood;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import com.terminaldetector.drmd.world.micro.MicroGrid;

/** Surface-net relaxation of an engineered 4³ mask for moving hulls. A vertex is
 * owned by its eight incident samples, so both sides of a seam agree after edits.
 * Index bits are X, Z, Y as on MicroGrid. No state or sprite lives in the table. */
final class PanelContour {
    private PanelContour() {}
    private static final Point[] OFFSETS = new Point[256];

    static {
        for (int mask=1;mask<255;mask++) {
            // Pin edge-only contact and non-manifold saddles. A chip must not
            // grow a sliver towards another disconnected chip across a gap.
            if (!connected(mask) || !connected(255^mask)) continue;
            int crossings=0, sx=0, sy=0, sz=0;
            for (int axis=1;axis<=4;axis<<=1) for (int i=0;i<8;i++) {
                if ((i&axis)!=0 || ((mask>>i ^ mask>>(i|axis))&1)==0) continue;
                // Midpoint of the dual edge crossing the exposed quarter face.
                if (axis!=1) sx+=(i&1)==0 ? -1 : 1;
                if (axis!=4) sy+=(i&4)==0 ? -1 : 1;
                if (axis!=2) sz+=(i&2)==0 ? -1 : 1;
                crossings++;
            }
            if (sx==0 && sy==0 && sz==0) continue;
            // Cap at 5/64 block per axis. Thin spars retain a visible core.
            OFFSETS[mask]=new Point(offset(sx,crossings),offset(sy,crossings),offset(sz,crossings));
        }
    }

    private static double offset(int sum,int crossings) {
        return Math.clamp(5.0*sum/crossings,-2.5,2.5)/32.0;
    }

    private static boolean connected(int mask) {
        int seen=Integer.lowestOneBit(mask);
        while (true) {
            int adjacent=((seen&0x55)<<1)|((seen&0xaa)>>>1)|((seen&0x33)<<2)
                    |((seen&0xcc)>>>2)|((seen&15)<<4)|(seen>>>4);
            int next=seen|(mask&adjacent);
            if (next==seen) return seen==mask;
            seen=next;
        }
    }

    static Point project(Neighbourhood grid,Point original,int x,int y,int z) {
        int mask=0;
        for(int i=0;i<8;i++) {
            int a=x+(i&1)-1, b=y+(i>>2)-1, c=z+((i>>1)&1)-1;
            var block=grid.at(a>>2,b>>2,c>>2);
            // A full block or a machine renders its own square socket. Never
            // leave a hairline gap where a curved panel meets that socket.
            if (!block.rigid()) {
                if (block.mask()!=0 || block.anchor()) return original;
                continue;
            }
            if (block.mask()==MicroGrid.FULL) return original;
            if (MicroGrid.get(block.mask(),a&3,b&3,c&3)) mask|=1<<i;
        }
        var delta=OFFSETS[mask];
        return delta==null ? original : original.plus(delta);
    }
}
