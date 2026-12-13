package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SupportProjectionTest {
    @Test void arbitraryGravityAndRotationMatchExhaustiveCorners() {
        var random=new java.util.Random(15);
        var box=new BodyBounds(new Vec3(-10,.2,-7),new Vec3(-9,.7,-6.8));
        for(int i=0;i<500;i++) {
            var q=new Quat(random.nextGaussian(),random.nextGaussian(),random.nextGaussian(),random.nextGaussian()).normalized();
            var n=new Vec3(random.nextGaussian(),random.nextGaussian(),random.nextGaussian());
            double expected=Double.POSITIVE_INFINITY;
            for(double x:new double[]{-10,-9})for(double y:new double[]{.2,.7})for(double z:new double[]{-7,-6.8})
                expected=Math.min(expected,n.dot(q.rotate(new Vec3(x,y,z))));
            assertEquals(expected,box.nearestProjection(q.inverse().rotate(n)),1e-10);
        }
    }
}
