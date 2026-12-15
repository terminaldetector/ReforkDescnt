package com.terminaldetector.drmd.client.render.terrain;

/**
 * One small edit can touch both sides of all three section planes. Collect only
 * those sections. A second, unrelated cut or a burst must not turn a whole
 * explosion into synchronous terrain compilation. No packed world heights.
 */
final class SeamBatch {
    private static final int MAX_EDITS = 48;
    private int x0,y0,z0,x1,y1,z1,edits;

    void add(int x, int y, int z) {
        if (edits > MAX_EDITS) return;
        int a=(x-1)>>4, b=(y-1)>>4, c=(z-1)>>4;
        int d=(x+1)>>4, e=(y+1)>>4, f=(z+1)>>4;
        if (a==d && b==e && c==f) return;
        if (edits++ == 0) {
            x0=a; y0=b; z0=c; x1=d; y1=e; z1=f;
        } else {
            x0=Math.min(x0,a); y0=Math.min(y0,b); z0=Math.min(z0,c);
            x1=Math.max(x1,d); y1=Math.max(y1,e); z1=Math.max(z1,f);
            if (x1-x0>1 || y1-y0>1 || z1-z0>1) edits=MAX_EDITS+1;
        }
    }

    boolean empty() { return edits==0; }
    boolean ready() { return edits>0 && edits<=MAX_EDITS; }
    boolean contains(int sx,int sy,int sz) {
        return ready() && sx>=x0 && sx<=x1 && sy>=y0 && sy<=y1 && sz>=z0 && sz<=z1;
    }
    void clear() { edits=0; }
}
