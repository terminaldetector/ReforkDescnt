package com.terminaldetector.drmd.world.orbit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.terminaldetector.drmd.world.level.PlanetScale;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EarthHaloArtTest {
    private static JsonObject presetResource(String preset, String file) throws IOException {
        String path = "/resourcepacks/"+preset+"/data/drmd/"+file+".json";
        var data = EarthHaloArtTest.class.getResourceAsStream(path);
        assertNotNull(data, path);
        try (var reader = new InputStreamReader(data, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    @Test void bothLegacyPresetsGenerateAndRefineTheSameBeltInCubicSpace() throws IOException {
        for (String preset : List.of("ungravity_continuum", "ungravity_cubic_moon")) {
            var world = presetResource(preset, "worldgen/world_preset/"+preset);
            var generator = world.getAsJsonObject("dimensions").getAsJsonObject("minecraft:overworld")
                    .getAsJsonObject("generator");
            assertEquals("drmd:"+preset, generator.get("settings").getAsString());
            var settings = presetResource(preset, "worldgen/noise_settings/"+preset);
            var router = settings.getAsJsonObject("noise_router");
            var stock = router.getAsJsonObject("final_density").getAsJsonObject("argument");
            assertEquals("drmd:legacy_halo", stock.get("type").getAsString());
            assertEquals("drmd:"+preset, stock.get("terrain").getAsString());
            var surface = settings.getAsJsonObject("surface_rule").getAsJsonArray("sequence");
            assertEquals("drmd:legacy_halo", surface.get(0).getAsJsonObject().get("type").getAsString());
            var band = presetResource(preset, "bettercubicchunks/bands").getAsJsonObject("drmd:"+preset);
            int min = EarthHalo.LEGACY_DECK_Y - EarthHalo.WIDTH/2 - 16;
            int max = EarthHalo.LEGACY_DECK_Y + EarthHalo.WIDTH/2 + 16;
            assertTrue(min >= band.get("lod_sky_min_y").getAsInt());
            assertTrue(max <= band.get("lod_sky_max_y").getAsInt());
            assertTrue(max <= band.get("air_above_y").getAsInt());
        }
    }

    @Test void legacyCitadelAndAllRuinsReserveTheirInterpolationCornersAboveTheFlatCrust() {
        var scale = EarthHalo.LEGACY_SCALE;
        int deck = EarthHalo.LEGACY_DECK_Y;
        assertEquals(4160, deck);
        assertEquals(132096, EarthHalo.radius(scale));
        assertTrue(EarthHalo.legacyReserve(132032,4160,264)); // docking pad
        assertTrue(EarthHalo.legacyReserve(131994,4160,0));   // reactor
        assertFalse(EarthHalo.legacyReserve(132032,scale.earthCenterY(),264));
        assertFalse(EarthHalo.legacyReserve(0,deck,0));
        for (int sector = 0; sector < EarthHalo.SECTORS; sector++) {
            for (var part : HaloWorks.parts(sector)) {
                for (int u : new int[]{part.x0(), part.x1()}) {
                    for (int h : new int[]{part.h0(), part.h1()}) {
                        for (int v : new int[]{part.z0(), part.z1()}) {
                            var p = EarthHalo.worldPos(scale,deck,sector,u,h,v);
                            assertEquals(deck+u, p.getY());
                            for (int x=p.getX()&~3; x<=p.getX()+3; x+=4)
                                for (int y=p.getY()&~7; y<=p.getY()+7; y+=8)
                                    for (int z=p.getZ()&~3; z<=p.getZ()+3; z+=4)
                                        assertTrue(EarthHalo.legacyReserve(x,y,z));
                        }
                    }
                }
            }
        }
    }

    @Test void sectorsHaveDifferentSilhouettesAndClearApproaches() {
        for (int i=0;i<EarthHalo.SECTORS;i++) {
            assertEquals(i>0,HaloWorks.ruined(i));
            assertFalse(HaloWorks.parts(i).isEmpty());
            for (int j=0;j<i;j++) assertNotEquals(HaloWorks.parts(j),HaloWorks.parts(i));
            for (var scale: PlanetScale.values()) {
                var approach=EarthHalo.approach(scale,i);
                assertTrue(EarthHalo.deck(scale,approach.getX(),approach.getZ()));
                assertEquals(EarthHalo.worldPos(scale,i,0,12,184),approach);
                assertNull(HaloWorks.at(i,0,12,184));
            }
        }
        assertTrue(HaloWorks.towerTop(1,1,-1)>HaloWorks.towerTop(1,-1,1));
        assertTrue(HaloWorks.coreTop(2,0,0)<HaloWorks.coreTop(3,0,0));
        assertTrue(HaloWorks.towerTop(3,1,-1)<HaloWorks.towerTop(3,1,1));
    }

    @Test void oneActiveArcAndThreeRuinArcsHaveIndependentGaps() {
        assertEquals(4,EarthHalo.SECTORS);
        assertEquals(1000,EarthHalo.WIDTH);
        for(var scale:PlanetScale.values()) {
            int radius=EarthHalo.radius(scale);
            for(int i=0;i<4;i++) {
                double a=i*Math.PI*.5;
                assertEquals(Math.round(Math.cos(a)*radius),EarthHalo.centerX(scale,i));
                assertEquals(Math.round(Math.sin(a)*radius),EarthHalo.centerZ(scale,i));
                assertEquals(i,EarthHalo.sector(a));
                assertEquals(i,EarthHalo.sector(a-2*Math.PI));
                double limit=EarthHalo.halfArc(i);
                assertEquals(78.0,Math.toDegrees(limit*2),1e-9);
                assertEquals(12.0,Math.toDegrees(Math.PI/2-limit*2),1e-9);
                for(int side:new int[]{-1,1}) {
                    double inside=a+side*(limit-.002), outside=a+side*(limit+.002);
                    assertTrue(EarthHalo.deck(scale,(int)Math.round(radius*Math.cos(inside)),(int)Math.round(radius*Math.sin(inside))));
                    assertFalse(EarthHalo.deck(scale,(int)Math.round(radius*Math.cos(outside)),(int)Math.round(radius*Math.sin(outside))));
                }
            }
        }
        assertTrue(HaloWorks.parts(2).stream().anyMatch(p -> p.skin()==HaloWorks.Skin.AMBER));
        assertTrue(HaloWorks.parts(3).stream().anyMatch(p -> p.skin()==HaloWorks.Skin.RADIATOR));
    }

    @Test void localUpPointsToEarthAndTangentsFollowTheNextArc() {
        int[] x={1,0,-1,0}, z={0,1,0,-1};
        for(var scale:PlanetScale.values()) for(int i=0;i<4;i++) {
            int radius=EarthHalo.radius(scale);
            var pos=EarthHalo.worldPos(scale,i,37,124,-85);
            assertEquals(37,pos.getY()-scale.earthCenterY());
            assertEquals(radius-124,pos.getX()*x[i]+pos.getZ()*z[i]);
            int next=(i+1)%4;
            assertEquals(-85,pos.getX()*x[next]+pos.getZ()*z[next]);
            var top=EarthHalo.worldPos(scale,i,0,254,0);
            assertEquals(radius-254,Math.hypot(top.getX(),top.getZ()),1e-9);
            if (i==0) assertTrue(EarthHalo.reserve(scale,top.getX(),top.getY(),top.getZ()));
        }
    }

    @Test void cylindricalBeltHasExactlyOneThousandRowsAndNoHorizontalSkirt() {
        for(var scale:PlanetScale.values()) for(int i=0;i<4;i++) {
            int x=EarthHalo.centerX(scale,i),z=EarthHalo.centerZ(scale,i),y=EarthHalo.deckY(scale);
            for(int u=-501;u<=501;u++) {
                boolean inside=u>=-500 && u<500;
                assertEquals(inside,EarthHalo.deck(scale,x,y+u,z));
                if (inside) {
                    assertTrue(EarthHalo.candidate(scale,x,y+u,z));
                    assertTrue(EarthHalo.reserve(scale,x,y+u,z));
                }
            }
            for(int h:new int[]{-400,400}) {
                var old=EarthHalo.worldPos(scale,i,0,h,0);
                assertFalse(EarthHalo.candidate(scale,old.getX(),y,old.getZ()));
                assertFalse(EarthHalo.reserve(scale,old.getX(),y,old.getZ()));
            }
            // Away from a station test a non-cardinal radius, where the flat
            // station projection and a true cylindrical surface diverge.
            int radius=EarthHalo.radius(scale),v=radius/3;
            int outward=(int)Math.ceil(Math.sqrt((double)radius*radius-(double)v*v));
            var curved=EarthHalo.worldPos(scale,i,0,radius-outward,v);
            assertTrue(EarthHalo.deck(scale,curved.getX(),y,curved.getZ()));
            assertFalse(EarthHalo.deck(scale,curved.getX(),y+500,curved.getZ()));
            assertTrue(EarthHalo.deck(scale,curved.getX(),y-500,curved.getZ()));
            assertTrue(EarthHalo.deck(scale,curved.getX(),y+499,curved.getZ()));
        }
    }

    @Test void liftConnectsToFourDistinctWings() {
        var wings=EnumSet.noneOf(HaloWorks.Skin.class);
        for (int side:new int[]{-1,1}) for(int axis=0;axis<2;axis++) {
            for(int u=29;u<=125;u++) {
                int x=axis==0?side*u:0,z=axis==1?side*u:0;
                var floor=HaloWorks.at(0,x,HaloWorks.WALK,z);
                assertNotNull(floor);
                assertSame(floor,HaloWorks.at(0,x,HaloWorks.WALK+3,z));
                if(u<92) assertEquals(HaloWorks.Skin.WALKWAY,floor.skin());
                else wings.add(floor.skin());
            }
        }
        assertEquals(EnumSet.of(HaloWorks.Skin.FABRICATION,HaloWorks.Skin.GARDEN,
                HaloWorks.Skin.ARCHIVE,HaloWorks.Skin.POWER),wings);
        for(int h=205;h<=255;h++) assertNull(HaloWorks.at(0,0,h,0));
        for(int h=CitadelPier.DECK+5;h<=272;h++) {
            assertEquals(CitadelPier.Part.OPEN,CitadelPier.sample(CitadelPier.BERTH,h,0));
            assertNull(HaloWorks.at(0,0,h,CitadelPier.BERTH));
        }
    }

    @Test void farMeshAndIndexedBlocksAgreeAcrossInterpolationBoundaries() {
        for(int i=0;i<EarthHalo.SECTORS;i++) {
            List<HaloWorks.Part> parts=HaloWorks.parts(i);
            for(var p:parts) {
                assertTrue(p.x0()<=p.x1() && p.h0()<=p.h1() && p.z0()<=p.z1());
                for(int x:new int[]{p.x0(),p.x1()}) for(int z:new int[]{p.z0(),p.z1()})
                    for(int h:new int[]{p.h0(),p.h1()}) {
                        var expected=parts.stream().filter(b -> b.contains(x,h,z)).reduce((a,b)->b).orElseThrow();
                        assertSame(expected,HaloWorks.at(i,x,h,z));
                        for(var scale:PlanetScale.values()) {
                            var pos=EarthHalo.worldPos(scale,i,x,h,z);
                            int wx=pos.getX(),wy=pos.getY(),wz=pos.getZ();
                            for(int a=wx&~3;a<=wx+3;a+=4) for(int b=wy&~7;b<=wy+7;b+=8)
                                for(int c=wz&~3;c<=wz+3;c+=4) {
                                    assertTrue(EarthHalo.candidate(scale,a,b,c));
                                    assertTrue(EarthHalo.reserve(scale,a,b,c));
                                }
                        }
                    }
            }
        }
    }
}
