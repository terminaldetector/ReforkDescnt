package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.entity.model.FlightHullPose;
import com.terminaldetector.drmd.entity.model.ScannerRig;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class ScannerRigTest {
    @Test void sightLossAndUnconfirmedOrdersNeverPulseTheRadio() {
        var contact=new ScannerContact();
        var id=new UUID(0,1);
        contact.assign(id,Vec3d.ZERO,10);
        contact.delivered(10);
        assertEquals(ScannerContact.Phase.SEARCH,contact.phase(10,true));
        contact.observe(id,Vec3d.ZERO,11);
        assertEquals(ScannerContact.Phase.TRACK,contact.phase(11,true));
        contact.delivered(11);
        assertEquals(ScannerContact.Phase.RELAY,contact.phase(11,true));
        assertEquals(ScannerContact.Phase.SEARCH,contact.phase(13,true));
        contact.searched();
        assertEquals(ScannerContact.Phase.SWEEP,contact.phase(14,true));
        assertEquals(ScannerContact.Phase.OFF,contact.phase(15,false));
    }
    @Test void opticalPortAndAftVolumeFollowPitchedBankedScaledFrame() {
        for(float pitch:new float[]{-90,-10,33,90})for(float scale:new float[]{.5f,1,3}){
            var origin=new Vec3d(-30123.75,210092,539802.5);
            var rig=new ScannerRig(origin,FlightHullPose.physicalRotation(49,pitch,70),scale);
            var forward=Vec3d.fromPolar(pitch,49);
            var a=rig.trace(origin.add(forward.multiply(3)),origin).orElseThrow();
            var b=rig.trace(origin.subtract(forward.multiply(3)),origin).orElseThrow();
            assertTrue(rig.hitsOptics(a));assertFalse(rig.hitsOptics(b));
            assertEquals(ScannerRig.GLASS_Z*scale/16,origin.distanceTo(a),1e-5);
            for(int i=0;i<3;i++){
                double angle=i*ScannerRig.ARM_ANGLE;
                var pod=new Vec3d(ScannerRig.POD_RADIUS*Math.cos(angle),ScannerRig.POD_RADIUS*Math.sin(angle),0);
                var edge=rig.trace(rig.world(pod.add(0,0,20)),rig.world(pod)).orElseThrow();
                assertEquals(3.75,rig.local(edge).z,1e-5);
                assertFalse(rig.hitsOptics(edge));
            }
        }
    }
}
