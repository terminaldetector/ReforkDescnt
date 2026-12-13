package com.terminaldetector.drmd.client.compat;

import org.junit.jupiter.api.Test;
import static com.terminaldetector.drmd.client.compat.OptiFineBridge.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

public class OptiFineBridgeTest {
    public static final class State {
        static boolean shaders,fast;
        public static boolean isShadowPass;
        public static boolean isShaders(){return shaders;}
        public static boolean isFastRender(){return fast;}
    }

    @Test void absentAndUnknownImplementationsAreDistinct() {
        var loader=getClass().getClassLoader();
        var absent=OptiFineBridge.Probe.resolve(loader,"not.installed.Config",State.class.getName());
        assertEquals(ABSENT,absent.mode());
        assertFalse(absent.mode().ownsTargets());
        var incompatible=OptiFineBridge.Probe.resolve(loader,State.class.getName(),String.class.getName());
        assertEquals(UNKNOWN,incompatible.mode());
        assertTrue(incompatible.mode().ownsSky());
        assertFalse(incompatible.shadowPass());
    }

    @Test void livePackAndShadowSwitchesDoNotRequireRestart() {
        var name=State.class.getName();
        var probe=OptiFineBridge.Probe.resolve(getClass().getClassLoader(),name,name);
        try {
            assertEquals(STANDARD,probe.mode());
            State.fast=true;
            assertEquals(FAST_RENDER,probe.mode());
            assertTrue(probe.mode().ownsTargets());
            assertFalse(probe.mode().ownsSky());
            State.shaders=true;
            assertEquals(SHADERS,probe.mode());
            assertTrue(probe.mode().ownsSky());
            assertFalse(probe.shadowPass());
            State.isShadowPass=true;
            assertTrue(probe.shadowPass());
            State.isShadowPass=State.fast=State.shaders=false;
            assertFalse(probe.shadowPass());
            assertEquals(STANDARD,probe.mode());
        } finally { State.isShadowPass=State.fast=State.shaders=false; }
    }
}
