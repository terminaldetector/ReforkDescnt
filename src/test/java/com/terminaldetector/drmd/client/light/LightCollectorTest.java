package com.terminaldetector.drmd.client.light;

import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LightCollectorTest {
    @Test void finiteViewAndLongLaserAtCubicAltitude() {
        var eye=new Vec3d(20_000_000.125,516_000.125,-12_000_000);
        var lights=new LightCollector();
        lights.begin(eye,new Matrix4f().perspective(1f,1f,.05f,256f));
        lights.point(eye.add(0,0,15),0xffffff,4,1);
        lights.point(eye.add(0,0,-300),0xffffff,5,1);
        lights.point(eye.add(0,0,-2),0xffffff,Float.NaN,1);
        assertEquals(0,lights.size);
        lights.segment(eye.add(-90,.125,-2),eye.add(90,.125,-2),0xff8000,4,1);
        assertEquals(1,lights.size);
        assertEquals(.125f,lights.start[1]);
        assertEquals(90,lights.end[0]);
        assertEquals(128f/255,lights.tint[1]);
    }

    @Test void busyBaseRetainsTransientAndReleasesAllLightsOnNextFrame() {
        var lights=new LightCollector();
        lights.begin(Vec3d.ZERO,new Matrix4f());
        lights.point(Vec3d.ZERO,0xff0000,5,.85f);
        lights.blocks();
        for(int i=0;i<100;i++)lights.point(new Vec3d(.25,0,0),0x0000ff,6,.9f);
        assertEquals(24,lights.size);
        assertEquals(1,lights.tint[0]);
        lights.begin(Vec3d.ZERO,new Matrix4f());
        assertEquals(0,lights.size);
    }
}
