package com.terminaldetector.drmd.client.input;

import org.junit.jupiter.api.Test;
import static com.terminaldetector.drmd.client.input.ModuleButton.Result.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ModuleButtonTest {
    @Test void swapConsumesBothClicksEvenWhenTheSecondIsHeld() {
        ModuleButton b=new ModuleButton();
        assertEquals(IDLE,b.tick(true,1,true));
        assertEquals(IDLE,b.tick(false,0,false));
        assertEquals(CYCLE,b.tick(true,1,true));
        assertEquals(IDLE,b.tick(true,0,true));
        assertEquals(IDLE,b.tick(false,0,false));
        assertEquals(FIRE,b.tick(true,1,false));
    }
    @Test void noSpareDoesNotDelayAndHoldKeepsFiringUntilReleased() {
        ModuleButton b=new ModuleButton();
        assertEquals(FIRE,b.tick(true,1,false));
        assertEquals(FIRE,b.tick(true,0,false));
        assertEquals(IDLE,b.tick(false,0,false));
        assertEquals(IDLE,b.tick(true,1,true));
        assertEquals(FIRE,b.tick(true,0,true));
        assertEquals(FIRE,b.tick(true,0,true));
        assertEquals(IDLE,b.tick(false,0,false));
    }
    @Test void shortTapSurvivesBetweenFramesAndMenuCancelsPendingAction() {
        ModuleButton b=new ModuleButton();
        assertEquals(CYCLE,b.tick(false,2,true));
        assertEquals(IDLE,b.tick(false,1,true));
        for(int i=0;i<3;i++)assertEquals(IDLE,b.tick(false,0,false));
        assertEquals(FIRE,b.tick(false,0,false));
        assertEquals(IDLE,b.tick(false,0,false));
        assertEquals(IDLE,b.tick(false,1,true));
        b.clear();
        for(int i=0;i<5;i++)assertEquals(IDLE,b.tick(false,0,false));
    }
}
