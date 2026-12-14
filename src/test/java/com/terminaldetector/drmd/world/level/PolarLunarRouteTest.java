package com.terminaldetector.drmd.world.level;

import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PolarLunarRouteTest {
    @Test void fromPolarSeaToLowerGalleryAndUpBothRamps() {
        for (var scale:PlanetScale.values()) for (int seed=0;seed<2;seed++) {
            var s=BabelComplex.site(scale,seed);
            for (int d=492;d<=660;d++)
                walk(s,0,Math.clamp(d-704,-128,-48),d);
            for (int side:new int[]{1,-1}) {
                for(int x=0;x<=19;x++) walk(s,side*x,-48,660);
                for(int d=600;d<=660;d++) walk(s,side*19,Math.clamp(608-d,-48,0),d);
            }
            double r=scale.earthRadius();
            for (int d=680;d<1600;d+=40) {
                double y=scale.earthCenterY()+Math.sqrt(r*r-s.x()*s.x()-d*d);
                assertTrue(PlanetCoast.height(scale,s.x(),y,-d,0,seed)<-18);
                if (d==680) assertTrue(s.y()+BabelHarbour.DECK_Y>y);
            }
        }
    }

    private static void walk(BabelComplex.Site site,int x,int h,int d) {
        var block=site.cell(site.x()+x,site.y()+h,-d);
        assertNotNull(block);
        assertNotEquals(BabelComplex.Cell.AIR,block);
        for (int i=1;i<=2;i++)
            assertEquals(BabelComplex.Cell.AIR,site.cell(site.x()+x,site.y()+h+i,-d));
    }

    @Test void eachLayerHasTwoRoutesAndTheLoadingShaftIsOpenFromSpace() {
        for(var scale:PlanetScale.values()) {
            var plan=LunarDistricts.of(scale);
            int x=LunarDistricts.bayX(), z=LunarDistricts.bayZ();
            for(int i=0;i<7;i++) {
                int y=plan.altitude(i);
                assertEquals(ArchonMoon.Layer.values()[i+1],scale.moonLayer(x,y,z));
                for (int u=12;u<=256;u++) {
                    assertTrue(plan.wall(ArchonMoon.CENTER_X-u,y,z)<=-12);
                    assertTrue(plan.wall(ArchonMoon.CENTER_X-u,y+24,z-192)<=-12);
                }
                for (int d=12;d<=192;d++) {
                    int h=y+Math.min(24,d/6);
                    assertTrue(plan.wall(x,h,z-d)<=-12);
                    assertTrue(plan.wall(ArchonMoon.CENTER_X,h,z-d)<=-12);
                }
            }
            for(int y=ContinuumAltitudeProfile.MOON_BASE_Y;y<=plan.altitude(1);y+=4)
                assertTrue(plan.wall(x+50,y,z+50)<=-12);
            var power=plan.hangarPower();
            assertEquals(0,plan.wall(power.getX(),power.getY(),power.getZ()));
        }
    }

    @Test void captureOrUnloadCannotReissueAReservedHangar() {
        var saved=new LunarDefenseSystem.Saved();
        assertTrue(saved.reserveHangar(UUID.randomUUID()));
        var reloaded=LunarDefenseSystem.Saved.read(saved.writeNbt(new NbtCompound(),null),null);
        assertFalse(reloaded.reserveHangar(UUID.randomUUID()));
        assertTrue(reloaded.reserve(1));
    }
}
