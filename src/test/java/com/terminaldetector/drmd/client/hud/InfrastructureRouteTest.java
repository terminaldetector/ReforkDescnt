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
    @Test void columnWorldAscendsLocallyAndEntersEachBerthFromTheInnerLane() {
        for (var sector : new Transfer[]{Transfer.CITADEL,Transfer.SPIRE,Transfer.GALLERY,Transfer.RELAY}) {
            var scale=EarthHalo.LEGACY_SCALE;
            var berth=InfrastructureRoute.ringPort(scale,sector.sector)
                    .up(EarthHalo.LEGACY_DECK_Y-EarthHalo.deckY(scale));
            var route=new InfrastructureRoute(sector);
            assertEquals(Vec3d.ofCenter(berth), route.destination().point());
            for (var start : new Vec3d[]{new Vec3d(0,70,0),
                    new Vec3d(EarthHalo.radius(scale)+200,EarthHalo.LEGACY_DECK_Y,0)}) {
                var leg=route.guide(start);
                assertEquals(start.x,leg.next().point().x);
                assertEquals(start.z,leg.next().point().z);
                for (int i=0; i<8 && !leg.arrived(); i++) {
                    var step=route.guide(leg.next().point());
                    assertTrue(step.remaining()<leg.remaining());
                    leg=step;
                }
                assertTrue(leg.arrived());
                assertEquals(route.destination(),leg.next());
            }
        }
    }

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
        assertEquals(157,upright.degrees());
        assertEquals(upright.degrees(),rolled.degrees());
        assertEquals(0,new InfrastructureRoute.Bearing(0,0,5).degrees());
        assertEquals(90,new InfrastructureRoute.Bearing(0,-5,0).degrees());
        assertEquals(180,new InfrastructureRoute.Bearing(0,0,-5).degrees());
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
            var expected=new Vec3d(EarthHalo.radius(scale)-CitadelPier.DECK-5+.5,
                    EarthHalo.deckY(scale)+.5,CitadelPier.BERTH+.5);
            assertEquals(expected,yard.destination().point());
            assertEquals(site.x()+BabelComplex.LAUNCH_PAD+.5,tower.destination().point().x);
            assertEquals(site.z()+.5,tower.destination().point().z);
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

    @Test void fourRingRoutesUseThePierAndThreeRuinPortsAtQuarterTurns() {
        var ports = new Transfer[]{Transfer.CITADEL,Transfer.SPIRE,Transfer.GALLERY,Transfer.RELAY};
        assertEquals(ports.length,EarthHalo.SECTORS);
        for (var scale:PlanetScale.values()) for (int i=0;i<ports.length;i++) {
            var trip=new InfrastructureRoute(scale,ports[i]);
            assertEquals(i,trip.destination().transfer().sector);
            var p=trip.destination().point();
            assertEquals(i,EarthHalo.sector(Math.atan2(p.z,p.x)));
            double angle=i*Math.PI/2;
            assertEquals(EarthHalo.radius(scale)*Math.cos(angle),EarthHalo.centerX(scale,i),1e-6);
            assertEquals(EarthHalo.radius(scale)*Math.sin(angle),EarthHalo.centerZ(scale,i),1e-6);
            assertEquals(Math.toRadians(39),EarthHalo.halfArc(i),1e-9);
            assertEquals(EarthHalo.deckY(scale)+.5,p.y);
            double radial=(p.x-.5)*Math.cos(angle)+(p.z-.5)*Math.sin(angle);
            double tangent=(p.z-.5)*Math.cos(angle)-(p.x-.5)*Math.sin(angle);
            assertEquals(i==0 ? CitadelPier.DECK+5 : 12,EarthHalo.radius(scale)-radial,1e-6);
            assertEquals(i==0 ? CitadelPier.BERTH : 184,tangent,1e-6);
            if (i!=0) assertEquals(Vec3d.ofCenter(EarthHalo.approach(scale,i)),p);
        }
    }

    @Test void everySectorConnectsToItsNeighboursAndToTheLunarAxisAtAllScales() {
        for (var scale:PlanetScale.values()) {
            var site = BabelComplex.site(scale,1);
            var moon = new InfrastructureRoute(scale,Transfer.FAR,site);
            var tower = new InfrastructureRoute(scale,Transfer.BABEL,site);
            var sectors = new InfrastructureRoute[EarthHalo.SECTORS];
            for (var target:Transfer.values()) if (target.sector>=0) {
                var trip = new InfrastructureRoute(scale,target,site);
                assertNull(sectors[target.sector]);
                sectors[target.sector]=trip;
            }
            for (int i=0; i<sectors.length; i++) {
                var trip = sectors[i];
                assertNotNull(trip);
                var at = trip.destination().point();
                fly(scale,moon,at);
                fly(scale,trip,tower.destination().point());
                for (int j=0;j<sectors.length;j++) {
                    if (i==j) continue;
                    var target = sectors[j];
                    if (j==(i+1)%sectors.length) {
                        // This also checks the wrap between the relay ruins and the pier.
                        double arc = 2*Math.PI*EarthHalo.radius(scale)/sectors.length;
                        assertTrue(target.guide(at).remaining() < arc*1.05);
                        var step=target.guide(at);
                        int chords=0;
                        while (step.next()!=target.destination() && chords<=12) {
                            var fix=step.next().point();
                            assertEquals(EarthHalo.deckY(scale)+.5,fix.y);
                            assertEquals(EarthHalo.radius(scale)-512,Math.hypot(fix.x,fix.z),2.0);
                            step=target.guide(step.next().point());
                            chords++;
                        }
                        // Two holding points and eight intervening orbital fixes.
                        assertEquals(10,chords);
                    }
                    fly(scale,target,at);
                }
            }
        }
    }

    @Test void outerArrivalsClearBothAxialRimsBeforeTurningInToPort() {
        for (var scale:PlanetScale.values()) for (var target:Transfer.values()) {
            if (target.sector<0) continue;
            var route=new InfrastructureRoute(scale,target);
            for (int side:new int[]{-1,1}) {
                var start=Vec3d.ofCenter(EarthHalo.worldPos(scale,target.sector,side*28,-384,146));
                var first=route.guide(start);
                var lip=first.next().point();
                assertEquals(start.x,lip.x);
                assertEquals(start.z,lip.z);
                assertTrue((lip.y-EarthHalo.deckY(scale))*side > EarthHalo.WIDTH/2+16);
                var across=route.guide(lip);
                assertTrue(across.remaining()<first.remaining());
                var inside=across.next().point();
                assertEquals(lip.y,inside.y);
                assertTrue(Math.hypot(inside.x,inside.z)<EarthHalo.radius(scale)-300);
                for (int n=0;n<=128;n++) {
                    outsideRing(scale,start.lerp(lip,n/128.0));
                    outsideRing(scale,lip.lerp(inside,n/128.0));
                }
                fly(scale,route,inside);
            }
        }
    }

    private static void outsideRing(PlanetScale scale,Vec3d p) {
        assertFalse(EarthHalo.candidate(scale,(int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z)));
    }

    private static void clearLeg(PlanetScale scale,Vec3d a,Vec3d b) {
        var delta=b.subtract(a);
        var origin=a.subtract(0,scale.earthCenterY(),0);
        var closest=a.lerp(b,Math.clamp(-origin.dotProduct(delta)/delta.lengthSquared(),0,1));
        assertTrue(-scale.depth(closest.x,closest.y,closest.z)>=2000);
        // A straight chord stays inside the cylinder if both endpoints do.
        // Only the last, radial, leg may enter the station's bounding volume.
        double ra=Math.hypot(a.x,a.z), rb=Math.hypot(b.x,b.z);
        if (Math.max(ra,rb)<=EarthHalo.radius(scale)-300) return;
        var dock=ra>rb?a:b;
        var entry=ra>rb?b:a;
        int sector=EarthHalo.sector(Math.atan2(dock.z,dock.x));
        assertEquals(Vec3d.ofCenter(InfrastructureRoute.ringPort(scale,sector)),dock);
        assertEquals(Vec3d.ofCenter(EarthHalo.worldPos(scale,sector,0,512,
                sector==0?CitadelPier.BERTH:184)),entry);
    }

    private static void fly(PlanetScale scale, InfrastructureRoute route, Vec3d at) {
        var leg = route.guide(at);
        for (int n=0; n<26 && !leg.arrived(); n++) {
            var next = leg.next().point();
            clearLeg(scale,at,next);
            at = next;
            var previous = leg;
            leg = route.guide(at);
            assertTrue(leg.remaining()<previous.remaining());
        }
        assertTrue(leg.arrived());
        assertEquals(route.destination(),leg.next());
    }
}
