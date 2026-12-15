package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.BabelComplex;
import com.terminaldetector.drmd.world.orbit.CitadelPier;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.client.hud.InfrastructureRoute.Transfer;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InfrastructureRouteTest {
    @Test void bothEntrancesReachAllDistrictDestinationsByActualLinks() {
        for (var scale : PlanetScale.values()) for (var zone : Zone.values()) for (var node : Node.values())
            for (var entry : new Node[]{Node.MAIN,Node.SERVICE}) {
                var route=new InfrastructureRoute(scale,zone,node,entry);
                var leg=route.guide(new Vec3d(0,70,0));
                assertNull(leg.next().zone());
                assertEquals(entry, leg.next().node());
                for (int i=0;i<38 && !leg.arrived();i++) {
                    var current=leg.next();
                    var next=route.guide(current.point());
                    assertTrue(next.remaining()<leg.remaining());
                    if (!next.arrived()) {
                        if (current.zone()==next.next().zone()) {
                            assertTrue(PlanetInfrastructure.neighbors(current.node()).contains(next.next().node()));
                        } else {
                            assertEquals(current.node(),next.next().node());
                            assertTrue(current.node()==Node.MAIN || current.node()==Node.SERVICE);
                        }
                    }
                    leg=next;
                }
                assertTrue(leg.arrived());
                assertEquals(route.destination(),leg.next());
            }
    }

    @Test void aMidShaftTurnKeepsThePilotInTheShaftAndReversesTheDirection() {
        var deep=new InfrastructureRoute(PlanetScale.REALISM,Zone.CORE,Node.POWER,Node.MAIN);
        var shallow=new InfrastructureRoute(PlanetScale.REALISM,Zone.SURFACE,Node.MAIN,Node.MAIN);
        var pos=new Vec3d(257,-5000,160);
        var down=deep.guide(pos).next();
        var up=shallow.guide(pos).next();
        assertEquals(Node.SERVICE,down.node());
        assertEquals(Node.SERVICE,up.node());
        assertTrue(down.point().y<pos.y && up.point().y>pos.y);
    }

    @Test void pilotBearingFollowsRollAndRetainsDepthForTargetsBehindTheShip() {
        var delta=new Vec3d(-3,4,-12);
        var forward=new Vec3d(0,0,1);
        var upright=InfrastructureRoute.bearing(delta,forward,new Vec3d(0,1,0));
        var rolled=InfrastructureRoute.bearing(delta,forward,new Vec3d(-1,0,0));
        assertEquals(new InfrastructureRoute.Bearing(3,4,-12),upright);
        assertEquals(new InfrastructureRoute.Bearing(-4,3,-12),rolled);
    }

    @Test void serviceDecksAndAllLunarBaysReachTheOppositePoleAndEarth() {
        for (var scale:PlanetScale.values()) {
            for (var target:InfrastructureRoute.Transfer.values()) {
                if (target==InfrastructureRoute.Transfer.SHAFT) break;
                var route=new InfrastructureRoute(scale,target);
                for (var start:new Vec3d[]{new Vec3d(0,128,0),new Vec3d(2048,scale.moonTopY()+100,0),
                        new Vec3d(1792,11000,0)}) {
                    var leg=route.guide(start);
                    for (int i=0; i<28 && !leg.arrived(); i++) {
                        var next=route.guide(leg.next().point());
                        assertTrue(next.remaining()<leg.remaining(),target.name());
                        leg=next;
                    }
                    assertTrue(leg.arrived(),target.name());
                    assertEquals(target,leg.next().transfer());
                }
            }
        }
    }

    @Test void polarCrownAndShipyardConnectToTheLunarAxisWithoutCuttingThroughEarth() {
        for (var scale:PlanetScale.values()) for(int seed=0;seed<2;seed++) {
            var site=BabelComplex.site(scale,seed);
            var yard=new InfrastructureRoute(scale,Transfer.CITADEL,site);
            var tower=new InfrastructureRoute(scale,Transfer.BABEL,site);
            var moon=new InfrastructureRoute(scale,Transfer.FAR,site);
            var expected=new Vec3d(EarthHalo.radius(scale)+.5,
                    EarthHalo.deckY(scale)+CitadelPier.DECK+5.5,CitadelPier.BERTH+.5);
            assertEquals(expected,yard.destination().point());
            assertEquals(site.x()+BabelComplex.LAUNCH_PAD+.5,tower.destination().point().x);
            var at=tower.destination().point();
            for(var route:new InfrastructureRoute[]{yard,moon,yard,tower}) {
                for(int n=0;n<24;n++) {
                    var leg=route.guide(at);
                    if (leg.arrived()) break;
                    var target=leg.next().point();
                    for (int j=0;j<=16;j++) {
                        var point=at.lerp(target,j/16.);
                        assertTrue(-scale.depth(point.x,point.y,point.z)>=2000);
                    }
                    at=target;
                }
                assertTrue(route.guide(at).arrived());
            }
        }
    }
}
