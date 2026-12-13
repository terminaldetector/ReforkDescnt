package com.terminaldetector.drmd.world.level;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.*;

class PlanetGeologyTest {
    @Test void connectedRoutesHaveSixSeparatePlayableHubsEvenOnLight() {
        for (var scale:PlanetScale.values()) {
            for (var zone:PlanetGeology.Zone.values()) {
                int y=PlanetGeology.hubY(scale,zone.ordinal());
                assertEquals(zone,PlanetGeology.zone(scale,scale.depth(256,y,80)));
                for(int z=0;z<=160;z++)
                    assertTrue(PlanetGeology.passage(scale,256,y,z)<-4);
            }
            for (int y=64;y>=PlanetGeology.hubY(scale,5);y-=8) {
                assertTrue(PlanetGeology.passage(scale,256,y,0)<=-16);
                assertTrue(PlanetGeology.passage(scale,256,y,160)<=-9);
            }
        }
    }

    @Test void scaledReactorNodesAndShieldRetainTheirRealGameplayPositions() {
        for(var scale:PlanetScale.values()) {
            var state=new ArchonReactor.State();
            for(int i=0;i<4;i++) {
                var p=ArchonReactor.node(scale,i);
                assertEquals(i,ArchonReactor.nodeAt(scale,p.getX(),p.getY(),p.getZ()));
                assertEquals(i==3 ? ArchonMoon.Layer.REACTOR : ArchonMoon.Layer.SHIELD,
                        scale.moonLayer(p.getX(),p.getY(),p.getZ()));
                assertTrue(ArchonMoon.routeWall(p.getX(),p.getY(),p.getZ(),scale.moonCenterY())>0);
                state.observe(i,true,1);
                if(i<3) assertEquals(1,state.field(scale,Vec3d.ofCenter(p)),1e-8);
            }
        }
    }

    @Test void scaledCubeCornersAndEveryJunctionUseTheSameCoordinateFrame() {
        for(var scale:PlanetScale.values()) {
            int edge=scale.moonEdge()/2;
            int x=ArchonMoon.CENTER_X, cy=scale.moonCenterY();
            assertTrue(scale.moonDepth(x+edge-1,cy+edge-1,edge-1)>0);
            assertTrue(scale.moonDepth(x+edge+1,cy,0)<0);
            for(int h=10064;h<cy;h+=8)
                assertTrue(ArchonMoon.routeWall(x,h,0,cy)<=-16);
            for(int reference:new int[]{1000,6000,13000,20000,28000,30000,35000}) {
                int h=10064+(int)((long)reference*scale.moonEdge()/70000);
                boolean east=reference==6000 || reference==20000 || reference==30000;
                assertTrue(ArchonMoon.routeWall(x+(east?40:0),h,east?0:40,cy)<0);
            }
        }
    }
}
