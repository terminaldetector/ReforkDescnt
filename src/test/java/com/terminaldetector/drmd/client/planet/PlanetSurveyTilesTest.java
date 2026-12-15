package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class PlanetSurveyTilesTest {
    @Test void absoluteKeysProtectSignedSlotReuseAndEmptyReplacements() {
        var source = new PlanetSurveyTiles();
        var tile = new SurfaceSection();
        tile.set(31, 0, 40, 0x1256ad);
        source.receive(SectionKey.of(0, -1, -257), tile);
        var update = source.poll();
        assertEquals(255, update.slot());
        var data = update.encode(buffer());
        assertEquals(0x1256adff, data.getInt(4 * 31));
        assertEquals(0x1256ad10, data.getInt(4 * (32 * 32 + 7)));
        assertEquals(0xff7fff7e, data.getInt(4 * 32 * 42));
        assertNull(source.poll());
        source.receive(SectionKey.of(0, 15, -241), new SurfaceSection());
        var replaced = source.poll();
        assertEquals(update.slot(), replaced.slot());
        replaced.encode(data);
        assertEquals(0, data.getInt(4 * 31));
        assertEquals(0, data.getInt(4 * (32 * 32 + 7)));
        assertEquals(0x0f800f7f, data.getInt(4 * 32 * 42));
    }

    @Test void middleMipResolvesAQuarterOfTheLastCoarsePixelBeforeTheSignedKey() {
        var ground = new SurfaceSection();
        for (int v=30; v<32; v++) for (int u=30; u<32; u++) ground.set(u,v,63,0x0033ff);
        ground.set(28,28,63,0xff3300);
        var data = new PlanetSurveyTiles.Tile(255,-1,-1,ground).encode(buffer());
        assertEquals(0x3333cc50, data.getInt(4 * (32*32 + 63)), "5 of 16 observed, not 2 of 4");
        assertEquals(0xff330040, data.getInt(4 * (34*32 + 14*16 + 14)));
        assertEquals(0, data.getInt(4 * (34*32 + 254)));
        assertEquals(0x0033ffff, data.getInt(4 * (34*32 + 255)));
        assertEquals(0xff7fff7f, data.getInt(4 * 42*32));
    }

    @Test void unchangedSurveyReturnsAfterFlyingAcrossAnAtlasPeriod() {
        var client = PlanetClientState.INSTANCE;
        client.clear();
        try {
            var surface = new SurfaceSection();
            surface.set(0,0,78,0x99bbaa);
            byte[] data = surface.toBytes();
            long home = SectionKey.of(0,0,0);
            client.acceptSection(home,data);
            assertEquals(0,client.survey().poll().x());
            client.acceptSection(SectionKey.of(0,16,0),data);
            assertEquals(16,client.survey().poll().x());
            int before = client.observationRevision();
            client.acceptSection(home,data);
            assertEquals(0,client.survey().poll().x());
            assertEquals(before,client.observationRevision());
            client.acceptSection(home,data);
            assertNull(client.survey().poll(), "a resident copy needs no duplicate upload");
        } finally {
            client.clear();
        }
    }

    @Test void leavingThePacketWindowWithdrawsBothGeometryAndAtlasUntilRetransmission() {
        var client = PlanetClientState.INSTANCE;
        client.clear();
        try {
            var surface = new SurfaceSection();
            surface.set(0,0,78,0x99bbaa);
            var packet = surface.toBytes();
            long home = SectionKey.of(0,3,0);
            client.acceptSection(SectionKey.of(0,0,0),packet);
            client.acceptSection(home,packet);
            client.survey().poll();
            client.survey().poll();
            for (int i=0;i<512;i++) client.acceptSection(SectionKey.of(1,20+i,0),packet);
            assertEquals(78,client.observedHeight(0,0,0),"fixed ingress observations remain pinned");
            assertEquals(SurfaceSection.NO_HEIGHT,client.readForMesh().height(1536,0,0));
            assertEquals(0,client.survey().poll().encode(buffer()).getInt(0),"no ghost pixels");
            client.acceptSection(home,packet);
            assertEquals(78,client.readForMesh().height(1536,0,0));
            assertEquals(0x99bbaaff,client.survey().poll().encode(buffer()).getInt(0));
        } finally { client.clear(); }
    }

    @Test void sameMaterialCutsSurviveBothOrbitalTextureScales() {
        var ground = new SurfaceSection();
        ground.set(0, 0, 72, 0x808080, 0, 0x0100_0100_0100_0100L);
        var bytes = new PlanetSurveyTiles.Tile(0, 0, 0, ground).encode(buffer());
        assertEquals(0x606060ff, bytes.getInt(0));
        assertEquals(0x60606010, bytes.getInt(32*32*4));
        assertEquals(0, bytes.getInt(4), "unknown terrain stays transparent");
    }

    @Test void craterWallAcrossZeroRelightsItsNeighbourOnRepairAndAtlasEviction() {
        var source = new PlanetSurveyTiles();
        var floor = new SurfaceSection();
        floor.set(31, 0, 48, 0x808080);
        source.receive(SectionKey.of(0,-1,0),floor);
        assertEquals(0x808080ff, source.poll().encode(buffer()).getInt(31*4));

        var wall = new SurfaceSection();
        wall.set(0, 0, 64, 0x808080);
        long east = SectionKey.of(0,0,0);
        source.receive(east, wall);
        assertEquals(0x707070ff, westernEdge(source));
        var repaired = new SurfaceSection();
        repaired.set(0, 0, 48, 0x808080);
        source.receive(east, repaired);
        assertEquals(0x808080ff, westernEdge(source));
        source.receive(east, wall);
        assertEquals(0x707070ff, westernEdge(source));

        source.receive(SectionKey.of(0,16,0), wall);
        assertEquals(0x808080ff, westernEdge(source), "unrelated modulo neighbour cannot darken the rim");
    }

    private static int westernEdge(PlanetSurveyTiles source) {
        int colour = 0;
        for (var tile = source.poll(); tile != null; tile = source.poll()) {
            if (tile.x() == -1) colour = tile.encode(buffer()).getInt(31*4);
        }
        return colour;
    }

    private static ByteBuffer buffer() {
        return ByteBuffer.allocate(PlanetSurveyTiles.WIDTH * PlanetSurveyTiles.HEIGHT * 4);
    }

    @Test void burstsCoalesceAndReloadOnlyReplaysCurrentWorld() {
        var source = new PlanetSurveyTiles();
        var section = new SurfaceSection();
        source.receive(SectionKey.of(0, 5, 10), section);
        source.receive(SectionKey.of(0, 5, 10), section);
        source.receive(SectionKey.of(1, 2, 9), section);
        source.receive(SectionKey.of(0, 1, 0, 3), section);
        source.receive(SectionKey.of(0, 9000, -3), section);
        var latest = source.poll();
        assertNotNull(latest);
        assertNull(source.poll());
        source.replay();
        assertEquals(latest, source.poll());
        long epoch = source.epoch();
        source.clear();
        source.replay();
        assertNotEquals(epoch, source.epoch());
        assertNull(source.poll());
    }
}
