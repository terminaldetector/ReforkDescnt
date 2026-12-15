package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.world.micro.TerrainClassifier.Zone;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightMotionStepTest {
    private static final Vec3d FRONT = new Vec3d(0,0,1);
    private static final Vec3d RIGHT = new Vec3d(-1,0,0);
    private static final Vec3d UP = new Vec3d(0,1,0);

    @Test void firstCommandAfterCoastUsesPartialThrust() {
        float spool = FlightMotionStep.spool(0,true);
        assertEquals(.75f,spool);
        var start = FlightMotionStep.thrust(FRONT,RIGHT,UP,1,0,0,4200,1,spool);
        assertEquals(52.5*.75/20,start.z,1e-6);
        spool = FlightMotionStep.spool(spool,true);
        assertEquals(1f,spool);
        assertEquals(1f,FlightMotionStep.spool(FlightMotionStep.spool(spool,false),true));
        for (int i=0;i<6;i++) spool = FlightMotionStep.spool(spool,false);
        assertEquals(0f,spool);
        assertEquals(.75f,FlightMotionStep.spool(spool,true));
    }

    @Test void rollAndDiagonalThrustPreserveMagnitudeAndDirection() {
        var delta = FlightMotionStep.thrust(FRONT,UP,RIGHT.multiply(-1),1,1,1,4200,1,1);
        assertEquals(2.625,delta.length(),1e-6);
        assertEquals(FlightSystem.VERT_MULT,delta.x/delta.z,1e-6);
        assertEquals(FlightSystem.STRAFE_MULT,delta.y/delta.z,1e-6);
        assertEquals(Vec3d.ZERO,FlightMotionStep.thrust(FRONT,RIGHT,UP,0,0,0,4200,1,1));
    }

    @Test void gliderSkimsTerrainWithoutSlammingBackIntoItOrLosingSteering() {
        var blocked = FlightMotionStep.blockedComponents(new Vec3d(3,-.1,0),new Vec3d(3-1e-9,-.03,0));
        assertEquals(new Vec3d(0,-.1,0),blocked);
        assertEquals(0, CrashDamage.damageFor(blocked.length()*20));
        assertEquals(new Vec3d(60,0,0),FlightMotionStep.clipInward(new Vec3d(60,-2,0),blocked));
        assertEquals(new Vec3d(60,2,0),FlightMotionStep.clipInward(new Vec3d(60,2,0),blocked));
        var wall = FlightMotionStep.blockedComponents(new Vec3d(-3,.2,1),new Vec3d(-.3,.2,.25));
        assertTrue(CrashDamage.damageFor(wall.length()*20)>0);
        assertEquals(new Vec3d(0,4,-20),FlightMotionStep.clipInward(new Vec3d(-60,4,-20),wall));
    }

    @Test void clippedVelocityRetainsTangentAndCanDepartOnNextCommand() {
        var slide = FlightMotionStep.scrape(new Vec3d(0,0,.8),Zone.SMOOTH);
        assertEquals(.76,slide.z,1e-10);
        var away = FlightMotionStep.thrust(FRONT,RIGHT,UP,0,1,0,4200,1,1);
        var next = FlightMotionStep.dampAndLimit(slide.multiply(20).add(away),2.1,false,27.5);
        assertTrue(next.x<0 && next.z>12 && next.y==0);
        assertEquals(2,FlightMotionStep.dampAndLimit(next,0,false,2).length(),1e-8);
        var coast = FlightMotionStep.dampAndLimit(next,0,false,27.5);
        var braked = FlightMotionStep.dampAndLimit(next,0,true,27.5);
        assertEquals(.94,braked.length() / coast.length(),1e-7);
        assertEquals(0,braked.crossProduct(coast).length(),1e-10);
    }
}
