package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import net.minecraft.util.math.Box;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GravitySupportTest {
    @Test void tinyTiltOnlyOffersAProofForStationaryCompactDebris() {
        var g=new Vec3(0,-9.81,0);
        // Pose of the 5 x 5 roof from the loaded Continuum world.
        var q=new Quat(3.335218244730419e-5,3.374120073223589e-17,-.00010612362838560604,.9999999938127038);
        var body=new D6PhysicsBody().withMass(25).withRotation(q).withLinearVelocity(g.scaled(.05));
        assertFalse(GravitySupport.normalLanding(body,g,1));
        assertTrue(GravitySupport.aligned(GravitySupport.restCandidate(body,g,1,3.7)));
        assertNull(GravitySupport.restCandidate(body,g,1,64));
        assertEquals(q.normalized(),body.rotation());
        body.withLinearVelocity(new Vec3(.0001,-.49,0));
        assertNull(GravitySupport.restCandidate(body,g,1,3.7));
        body.withLinearVelocity(new Vec3(0,-2,0));
        assertNull(GravitySupport.restCandidate(body,g,1,3.7));
        body.withLinearVelocity(g.scaled(.05)).withAngularMomentum(new Vec3(.001,0,0));
        assertNull(GravitySupport.restCandidate(body,g,1,3.7));
    }

    @Test void unevenTerrainCanBalanceOnATriangleButNotAnEdgeOrAHighTip() {
        var support=new GravitySupport(new Vec3(8.5,69.5,8.5),Quat.IDENTITY,4,new Vec3(0,-9.81,0),1,1);
        var plate=new Box(6,68.98,6,11,69.98,11);
        support.contact(plate,new Box(10,68,6,10.5,69,6.5),.02);
        support.contact(plate,new Box(6,68,10,6.5,69,10.5),.02);
        assertFalse(support.balanced(.02));
        support.contact(plate,new Box(10,68,10,10.5,69,10.5),.02);
        assertTrue(support.balanced(.02));
        support.contact(plate,new Box(9,68,10,9.5,69.1,10.5),.12);
        assertFalse(support.balanced(.12));
    }

    @Test void supportsMustSurroundCentreAtTheSameDepth() {
        var centre=new Vec3(0,523201,0);
        var support=new GravitySupport(centre,Quat.IDENTITY,3,new Vec3(0,-9.81,0),1,1);
        var plate=new Box(-5,523200,-5,5,523201,5);
        for(int x:new int[]{-4,3})for(int z:new int[]{-4,3}) {
            if(x>0&&z>0)continue;
            support.contact(plate,new Box(x,523199,z,x+1,523200.125,z+1),.125);
        }
        assertFalse(support.balanced(.125));
        support.contact(plate,new Box(3,523199,3,4,523200.0625,4),.0625);
        assertFalse(support.balanced(.125));
        support.contact(plate,new Box(3,523199,3,4,523200.125,4),.125);
        assertTrue(support.balanced(.125));
        support.contact(plate,new Box(2,523199,2,3,523200.1875,3),.1875);
        assertFalse(support.balanced(.1875));
    }
    @Test void aSinglePatchMustStraddleTheCentreAndNotMerelyTouchIt() {
        var centre = new Vec3(0, 524101, 0);
        var support = new GravitySupport(centre, Quat.IDENTITY, 8, new Vec3(0,-9.81,0), 1, 1);
        var block = new Box(-.5,524100,-.5,.5,524101,.5);
        support.contact(block, new Box(0,524099,-.3,.3,524100.02,.3), .02);
        assertFalse(support.balanced(.02));
        support.contact(block, new Box(-.2,524099,-.25,.2,524100.03,.25), .03);
        assertTrue(support.balanced(.03));
    }

    @Test void changedGravityForcesAndMovementPreventReuse() {
        var g=new Vec3(9,0,0);
        var body=new D6PhysicsBody().withMass(2).withLinearVelocity(g);
        assertTrue(GravitySupport.normalLanding(body,g,0));
        body.withLinearVelocity(new Vec3(1,.0001,0));
        assertFalse(GravitySupport.normalLanding(body,g,0));
        body.withLinearVelocity(new Vec3(0,0,0));
        var patch=new GravitySupport(body.position(),body.rotation(),4,g,0,-1);
        patch.settle(body.position(),new Box(-1,-1,-1,1,1,1));
        body.applyForce(g.scaled(2));
        assertTrue(patch.unchanged(body,4,g));
        assertFalse(patch.unchanged(body,5,g));
        assertFalse(patch.unchanged(body,4,g.scaled(-1)));
        body.applyTorque(new Vec3(0,0,.001));
        assertFalse(patch.unchanged(body,4,g));
        body.clearAccumulators();body.applyForce(g.scaled(2));body.applyForce(new Vec3(0,0,.001));
        assertFalse(patch.unchanged(body,4,g));
    }
}
