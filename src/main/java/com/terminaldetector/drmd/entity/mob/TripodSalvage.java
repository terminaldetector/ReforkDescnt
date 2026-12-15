package com.terminaldetector.drmd.entity.mob;

import java.util.function.BooleanSupplier;

/** Separate from wear so a repaired side cannot pay out twice. */
final class TripodSalvage {
    private int claimed;
    int mask(){return claimed;}

    void restore(int saved,int modules){
        claimed=saved&3;
        // A broken side in a pre-salvage save has already lost its material.
        if((modules&255)==255)claimed|=1;
        if(((modules>>>8)&255)==255)claimed|=2;
    }

    boolean release(int side,BooleanSupplier publish){
        if(side!=-1&&side!=1)throw new IllegalArgumentException("tripod side");
        int bit=side<0?1:2;
        if((claimed&bit)!=0)return true;
        claimed|=bit;
        boolean transferred=false;
        try{
            transferred=publish.getAsBoolean();
            return transferred;
        }finally{
            if(!transferred)claimed&=~bit;
        }
    }
}
