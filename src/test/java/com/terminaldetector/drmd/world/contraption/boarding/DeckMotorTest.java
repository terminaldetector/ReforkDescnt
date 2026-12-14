package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DeckMotorTest {
    @Test void jumpKeepsTwoTangentsAndTakesNormalSpeedFromTheCarrierOnlyOnce() {
        var carrier=new Vec3d(.16,-.23,.41);
        var previous=new Vec3d(-.27,.35,-.32);
        for (var axis:new Vec3[]{new Vec3(0,-1,0),new Vec3(-1,0,0),new Vec3(2,3,-4).normalized()}) {
            var up=BoardingSystem.mc(axis);
            var motor=new DeckMotor(DeckMotor.align(Quat.IDENTITY,axis),carrier);
            var after=motor.jump(previous,.42);
            assertEquals(.42,after.subtract(carrier).dotProduct(up),1e-9);
            assertEquals(0,after.subtract(previous).crossProduct(up).length(),1e-9);
        }
    }

    @Test void bankedDragAndControlRemainContinuousThroughAFullRoll() {
        var frame=Quat.IDENTITY;
        var prior=new Vec3d(0,0,1);
        for(int i=1;i<=360;i++) {
            double angle=Math.toRadians(i);
            var up=new Vec3(0,Math.cos(angle),Math.sin(angle));
            frame=DeckMotor.align(frame,up);
            var forward=new DeckMotor(frame,Vec3d.ZERO).input(new Vec3d(0,0,1));
            assertEquals(0,forward.dotProduct(BoardingSystem.mc(up)),1e-9);
            assertTrue(forward.dotProduct(prior)>.999);
            var tangent=BoardingSystem.pure(forward);
            var damp=DeckMotor.damp(tangent.scaled(4).plus(up.scaled(-3)),up,.55,.98);
            assertEquals(-2.94,damp.dot(up),1e-9);
            assertEquals(2.2,damp.dot(tangent),1e-9);
            prior=forward;
        }
    }
}
