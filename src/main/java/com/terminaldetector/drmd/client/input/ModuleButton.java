package com.terminaldetector.drmd.client.input;

/** Distinguish a tap, a held tool and an intentional double tap. Delay
 * only when a replacement exists, never fire the old device on a double. */
final class ModuleButton {
    enum Result { IDLE, FIRE, CYCLE }
    private boolean previous, first, waiting, active, blocked;
    private int remaining;

    void clear(){previous=first=waiting=active=blocked=false;remaining=0;}

    Result tick(boolean down, int clicks, boolean canSwap) {
        boolean edge=clicks>0 || down&&!previous;
        previous=down;
        if(blocked){
            if(!down)blocked=false;
            return Result.IDLE;
        }
        if(active){
            if(down)return Result.FIRE;
            active=false;
        }
        if(edge){
            if(waiting || clicks>1 && canSwap){
                waiting=first=false;
                blocked=down;
                return Result.CYCLE;
            }
            if(!canSwap){
                active=down;
                return Result.FIRE;
            }
            waiting=true;
            first=down;
            remaining=4;
            return Result.IDLE;
        }
        if(!waiting)return Result.IDLE;
        if(first && down || --remaining==0){
            waiting=first=false;
            active=down;
            return Result.FIRE;
        }
        first=false;
        return Result.IDLE;
    }
}
