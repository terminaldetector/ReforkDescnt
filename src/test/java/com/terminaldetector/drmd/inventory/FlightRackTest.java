package com.terminaldetector.drmd.inventory;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightRackTest {
    @Test void inputsActivatePairsAndNeverTouchTheEngine(){
        for(int mask=0;mask<256;mask++){
            int physical=FlightRack.expand(mask);
            assertEquals(0,physical&16);
            assertEquals(mask&15,physical&15);
            for(int i:new int[]{0,1,5,6}){
                int peer=FlightRack.partner(i);
                assertEquals(i,FlightRack.partner(peer));
                assertEquals(FlightRack.trigger(i),FlightRack.trigger(peer));
                assertEquals((mask&(1<<FlightRack.trigger(i)))!=0,(physical&(1<<i))!=0);
            }
        }
        for(int i:new int[]{2,3,4})assertEquals(-1,FlightRack.partner(i));
    }
    @Test void classSelectionAndWideModules() {
        assertEquals(0,FlightRack.category("laser","laser"));
        assertEquals(1,FlightRack.category("rocket","guided"));
        assertEquals(2,FlightRack.category("unique","gravity_rail"));
        assertEquals(4,FlightRack.category("mine","mine_smart"));
        assertTrue(FlightRack.exclusive("rocket","mega_missile"));
        assertTrue(FlightRack.exclusive("unique","gravity_rail"));
        assertTrue(FlightRack.exclusive("rocket","rocket_heavy"));
        assertFalse(FlightRack.exclusive("rocket","guided"));
        assertFalse(FlightRack.exclusive("laser","laser"));
    }
    @Test void wheelCyclesAllSparesRegardlessOfInventoryOrder(){
        int[] spares={54,22,31};
        int current=14;
        for(int want:new int[]{22,31,54,14,22,31,54,14}){
            int best=-1,index=-1;
            for(int i=0;i<spares.length;i++)if(FlightRack.closer(current,best,spares[i])){
                best=spares[i];index=i;
            }
            assertEquals(want,best);
            spares[index]=current;
            current=best;
        }
        assertFalse(FlightRack.closer(54,-1,54));
    }
}
