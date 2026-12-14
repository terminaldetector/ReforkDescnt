package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Marking;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashSet;

import static com.terminaldetector.drmd.world.level.PlanetInfrastructure.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanetInfrastructureTest {
    @Test void aSingleLostRoomDoesNotCutOffAnyOtherNode() {
        for (var lost:Node.values()) {
            var reached=EnumSet.noneOf(Node.class);
            var open=new ArrayDeque<Node>();
            open.add(lost==Node.MAIN?Node.SERVICE:Node.MAIN);
            while (!open.isEmpty()) {
                var from=open.removeFirst();
                if (!reached.add(from)) continue;
                for (var next:neighbors(from)) {
                    assertTrue(neighbors(next).contains(from));
                    if (next!=lost) open.add(next);
                }
            }
            assertEquals(Node.values().length-1,reached.size());
        }
    }

    @Test void allAdvertisedRoutesFitTheNativeInterpolationLattice() {
        for (var scale:PlanetScale.values()) {
            var unique=new HashSet<BlockPos>();
            for (var zone:Zone.values()) for (var node:Node.values()) {
                var a=position(scale,zone,node);
                assertTrue(unique.add(a));
                assertEquals(zone,district(scale,a.getX(),a.getY(),a.getZ()));
                for (var next:neighbors(node)) {
                    if (next.ordinal()<node.ordinal()) continue;
                    var b=position(scale,zone,next);
                    int dx=b.getX()-a.getX(), dz=b.getZ()-a.getZ();
                    int steps=Math.max(Math.abs(dx),Math.abs(dz));
                    for (int i=0;i<=steps;i++) {
                        int x=a.getX()+Math.round((float)dx*i/steps);
                        int z=a.getZ()+Math.round((float)dz*i/steps);
                        assertEquals(zone,district(scale,x,a.getY(),z));
                        // Corners of a six-block glider envelope, including the service bypass.
                        for (int sx=-3;sx<=3;sx+=6) for (int sy=-3;sy<=3;sy+=6) for(int sz=-3;sz<=3;sz+=6)
                            assertTrue(interpolated(scale,x+sx,a.getY()+sy,z+sz)<0);
                    }
                }
            }
        }
    }

    @Test void powerAndLootAreExposedSolidBlocksWithVisibleLampContacts() {
        for (var scale:PlanetScale.values()) for (var zone:Zone.values()) {
            var power=powerCell(scale,zone);
            var cache=depotCache(scale,zone);
            int inward=Integer.signum(ContinuumTerrain.SHAFT_X-power.getX());
            assertEquals(Marking.POWER_CELL,finish(scale,power));
            assertEquals(Marking.CACHE,finish(scale,cache));
            assertTrue(PlanetGeology.passage(scale,position(scale,zone,Node.POWER).getX()+16*inward,power.getY(),144)>0,
                    "drillable separation outside the service tunnel");
            for (var cell:new BlockPos[]{power,cache,power.up(),power.down(),power.north(),power.south()}) {
                int x=cell.getX(),y=cell.getY(),z=cell.getZ();
                assertEquals(zone,district(scale,x,y,z));
                assertTrue(Math.abs(PlanetGeology.passage(scale,x,y,z))<=4);
                assertTrue(interpolated(scale,x,y,z)>0);
                for(int step=1;step<=24;step++) assertTrue(interpolated(scale,x+inward*step,y,z)<0);
                if (!cell.equals(power) && !cell.equals(cache)) assertEquals(Marking.INDICATOR,finish(scale,cell));
            }
        }
    }

    @Test void marketDocksKeepBothGliderApproachesClearAndTheCounterReachable() {
        for(var scale:PlanetScale.values()) for(int slot=0;slot<=Zone.values().length;slot++){
            var market=DistrictSettlement.get(scale,slot);
            var desk=market.herald;
            assertSame(market,DistrictSettlement.near(scale,desk.getX(),desk.getY(),desk.getZ()));
            assertEquals(BabelComplex.Cell.HERALD,market.cell(desk.getX(),desk.getY(),desk.getZ()));
            for(int dx:new int[]{-2,2}) {
                assertEquals(BabelComplex.Cell.DECK,market.cell(desk.getX()+dx,desk.getY()-1,desk.getZ()+2));
                for(int y=0;y<2;y++)assertEquals(BabelComplex.Cell.AIR,
                        market.cell(desk.getX()+dx,desk.getY()+y,desk.getZ()+2));
            }
            if(market.zone==null){
                for(int i=0;i<8;i++){
                    int x=market.center.getX(),y=67+i,z=48+i;
                    assertEquals(BabelComplex.Cell.STAIR_SOUTH,market.cell(x,y,z));
                    for(int h=1;h<=4;h++)assertEquals(BabelComplex.Cell.AIR,market.cell(x,y+h,z));
                }
                continue;
            }
            int sign=market.center.getX()<ContinuumTerrain.SHAFT_X?1:-1;
            for(int u=0;u<=76;u++)for(int dv:new int[]{0,Math.round(u*10f/19)})
                for(int y:new int[]{-3,0,3}) for(int z:new int[]{-3,0,3})
                    assertEquals(BabelComplex.Cell.AIR,market.cell(market.center.getX()+sign*u,
                            market.center.getY()+y,market.center.getZ()+dv+z));
        }
    }

    private static Marking finish(PlanetScale scale,BlockPos pos) {
        return marking(scale,pos.getX(),pos.getY(),pos.getZ());
    }

    // The profile interpolates final density on a 4x8x4 grid. All samples here are
    // inside the sealed gallery envelope, where noise cannot overwrite the lining.
    private static double interpolated(PlanetScale scale,int x,int y,int z) {
        int a=x&3,b=y&7,c=z&3;
        double result=0;
        for(int i=0;i<=4;i+=4) for(int j=0;j<=8;j+=8) for(int k=0;k<=4;k+=4) {
            double wall=PlanetGeology.passage(scale,x-a+i,y-b+j,z-c+k);
            result+=Math.clamp(wall/6,-1,1)*(i==0?4-a:a)*(j==0?8-b:b)*(k==0?4-c:c);
        }
        return result/128;
    }
}
