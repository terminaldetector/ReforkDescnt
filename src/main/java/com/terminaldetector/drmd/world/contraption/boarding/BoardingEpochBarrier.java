package com.terminaldetector.drmd.world.contraption.boarding;

/** A closed movement authority cannot be reopened by delayed network state.
 * Geometry may still be loading when an external vanilla position transfer arrives. */
public final class BoardingEpochBarrier {
    private int newest=-1,retired=-1,ack=-1;
    public boolean accepts(int epoch){return epoch>=0&&epoch>=newest&&epoch>retired;}
    public void observe(int epoch){if(accepts(epoch)&&epoch>newest){newest=epoch;ack=-1;}}
    /** A late snapshot cannot roll back a prediction already replayed on newer input.
     * Equal acknowledgments still carry fresh movement of a deck during an input stall. */
    public boolean observe(int epoch,int acknowledgment){
        if(!accepts(epoch)||acknowledgment < -1||acknowledgment==Integer.MAX_VALUE
                ||(epoch==newest&&acknowledgment<ack))return false;
        newest=epoch;ack=acknowledgment;return true;
    }
    public void retireThrough(int epoch){retired=Math.max(retired,epoch);}
    public void retireSeen(){retireThrough(newest);}
    public void reset(){newest=retired=ack=-1;}
}
