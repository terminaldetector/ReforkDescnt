package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceChart;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class HorizonChartTest {
    @Test void stationaryCameraRefreshesTheCutAndRestoresAnEvictedTileOnReturn() {
        var scale=PlanetScale.EXTREME;
        var face=SurfaceChart.NORTH;
        var state=PlanetClientState.INSTANCE;
        state.clear();
        try {
            var tile = new SurfaceSection();
            tile.set(0,0,12,0x112233);
            long key=face.key(scale,0,0);
            var source=state.surveyAt(scale,0,1500,0);
            state.acceptSection(key,tile.toBytes());
            assertEquals(12,source.poll().section().height(0,0));
            // The legacy north survey can share the exact GPU slot on Extreme.
            int alias=(SurfaceChart.tag(key)*PlanetSurveyTiles.TAG_STRIDE)&15;
            state.acceptSection(SectionKey.of(0,alias,0),tile.toBytes());
            assertNull(source.poll());
            tile.set(0,0,-4,0x223344);
            state.acceptSection(key,tile.toBytes());
            assertEquals(-4,source.poll().section().height(0,0));
            state.surveyAt(scale,0,scale.earthCenterY()-scale.earthRadius()-1500,0);
            state.acceptSection(SectionKey.of(0,alias,0),tile.toBytes());
            assertEquals(alias,source.poll().x());
            state.surveyAt(scale,0,1500,0);
            assertEquals(SurfaceChart.tag(key)*PlanetSurveyTiles.TAG_STRIDE,source.poll().x());
        } finally { state.clear(); }
    }

    @Test void viewAndGeneratorUseTheSamePhysicalAxesIncludingBelowVanilla() {
        for (var scale : PlanetScale.values()) for (var face : SurfaceChart.values()) {
            var chart = new HorizonChart(scale,face,18291L);
            double w=SurfaceChart.outwardAt(scale,-9005,57,0);
            var anchor=chart.world(-9005,scale.earthCenterY()+w,57);
            assertEquals(face,SurfaceChart.face(anchor.x,anchor.y-scale.earthCenterY(),anchor.z));
            var local = chart.local(anchor);
            assertEquals(-9005,local.x);
            assertEquals(57,local.z);
            assertEquals(PlanetCoast.height(scale,anchor.x,anchor.y,anchor.z,0,chart.salt()),
                    face.elevation(scale,chart.salt(),-9005,57),1e-8);
            var matrix = new Matrix4f();
            chart.rotate(matrix);
            var v = matrix.transformDirection(new Vector3f(2,3,4));
            var actual = chart.world(local.x+2,local.y+3,local.z+4).subtract(anchor);
            assertEquals(actual.x,v.x,1e-6);
            assertEquals(actual.y,v.y,1e-6);
            assertEquals(actual.z,v.z,1e-6);
        }
    }

    @Test void sideSurveyDrivesWorkerAndAtlasWithoutMirroringAnOldPolarTower() {
        var scale=PlanetScale.REALISM;
        var chart = new HorizonChart(scale,SurfaceChart.WEST,92);
        var tile = new SurfaceSection();
        tile.set(31,0,-23,0x112233,2,0);
        var tower = new SurfaceSection();
        tower.set(31,0,168,0xffffff);
        long key=chart.key(-8,8);
        var reader = new MeshSurfaceReader(k -> k==key ? tile : SectionKey.isColumn(k) ? tower : null,
                null,null,scale,chart);
        float expected=chart.project(-8,8,-23.5);
        assertEquals(expected,reader.height(-8,8,0));
        assertEquals(expected,reader.fineHeight(-8,8));
        assertEquals(0x112233,reader.colour(-8,8,0));
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.acceptSection(key,tile.toBytes());
            assertEquals(expected,state.chartGround(-8,8,chart));
            assertEquals(SurfaceSection.NO_HEIGHT,state.observedHeight(-8,8,0));
            var update=state.survey().poll();
            assertNotNull(update);
            assertEquals(-1+PlanetSurveyTiles.TAG_STRIDE*SurfaceChart.tag(key),update.x());
            var data=update.encode(ByteBuffer.allocate(4*PlanetSurveyTiles.HEIGHT*PlanetSurveyTiles.WIDTH));
            int i=(PlanetSurveyTiles.ELEVATION_ROW*32+31)*4;
            assertEquals(-94,(data.get(i)&255)+256*(data.get(i+1)&255)-32768);
            assertEquals(255,data.get(i+3)&255);
            tile.set(31,0,18,0x223344);
            state.acceptSection(key,tile.toBytes());
            assertEquals(chart.project(-8,8,18),state.chartGround(-8,8,chart));
            assertNotNull(state.survey().poll());
        } finally { state.clear(); }
    }
}
