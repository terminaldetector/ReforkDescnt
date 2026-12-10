package com.terminaldetector.drmd.world.level;

import org.junit.jupiter.api.Test;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import static org.junit.jupiter.api.Assertions.*;

class EngineeredLandscapeTest {
    @Test void megacityHasPiercedDecksConnectedByRaisedBridges() {
        var city = EngineeredLandscape.VERTICAL_MEGACITY;
        int deck = EngineeredLandscape.CITY_BASE + 192 * 6;
        for (int x = 170; x <= 346; x += 2)
            assertTrue(city.density(-1, x, deck, 128) > 0, "walkway at " + x);
        assertEquals(-1, city.density(-1, 128, deck, 128));
        assertEquals(-1, city.density(-1, 254, deck + 24, 128));
        var tower = EngineeredLandscape.towerAt(-180, -20);
        assertTrue(tower.roofY() >= 1968);
        assertTrue(city.density(-1, tower.centerX() + 40, tower.roofY(), tower.centerZ()) > 0);
        assertEquals(-1, city.density(-1, tower.centerX() + 40, tower.roofY() + 24, tower.centerZ()));
    }

    @Test void unpoweredMiningBenchIsInsideASideLabWithoutPluggingTheMainRoute() {
        var abyss = EngineeredLandscape.ABYSS_COMPLEX;
        for (int base : new int[]{-1024, -1536, -2048}) {
            assertTrue(abyss.density(-1, 176, base, 198) > 0, "drill host");
            assertTrue(abyss.density(-1, 176, base+1, 198) > 0, "receiver host");
            assertTrue(abyss.density(-1, 177, base, 198) > 0, "redstone lever host");
            assertTrue(abyss.density(-1, 176, base-6, 198) > 0, "lower ore seam");
            assertEquals(-1, abyss.density(-1, 176, base, 209), "open access from lab");
            assertEquals(-1, abyss.density(-1, 192, base, 192), "central floor volume");
        }
    }

    @Test void abyssConnectsLevelsAndRetainsGeologyAroundTheLinedRooms() {
        var abyss = EngineeredLandscape.ABYSS_COMPLEX;
        for (int y = -1408; y <= -1024; y += 4) assertEquals(-1, abyss.density(1, 128, y, 128));
        for (int x = 128; x <= 384; x += 4) assertEquals(-1, abyss.density(1, x, -1024, 128));
        assertEquals(-1, abyss.density(1, 192, -1024, 192));
        assertTrue(abyss.hasCladding(128, -1008, 205));
        assertEquals(.37, abyss.density(.37, 12, -960, 12));
        assertEquals(.37, abyss.density(.37, 128, 0, 128));
    }

    @Test void orbitalPairHasHollowInteriorsALinkAndASeparateRock() {
        var ruins = EngineeredLandscape.ORBITAL_RUINS;
        int y = 3584 + 384;
        assertEquals(-1, ruins.density(-1, 384 + 90, y, 384));
        assertTrue(ruins.density(-1, 384, y - 22, 384) > 0);
        assertTrue(ruins.hasCladding(384, y - 22, 384));
        assertTrue(ruins.density(-1, 384 + 164, y + 48, 384 + 152) > 0);
        assertFalse(ruins.hasCladding(384 + 164, y + 48, 384 + 152));
        assertEquals(.7, ruins.density(.7, 384, -3000, 384));
        assertEquals(.7, ruins.density(.7, 384, 45064, 384));
    }

    @Test void salvageStoresFitTheirOwningCubeIncludingTheTurnedDoorApron() {
        var straight = OrbitalRuinStore.site(new ChunkPos(29,23),0);
        assertEquals(new BlockPos(471,3954,382),straight.at(7,2,14));
        assertNull(OrbitalRuinStore.site(new ChunkPos(30,23),0));
        var chunk = new ChunkPos(-24,29);
        var turned = OrbitalRuinStore.site(chunk,0);
        assertNotNull(turned);
        BlockPos door = turned.at(7,2,14);
        assertEquals(door.west(),turned.at(7,2,15));
        for (int x : new int[]{0,14}) for (int y : new int[]{0,7}) for (int z : new int[]{0,15}) {
            BlockPos corner = turned.at(x,y,z);
            assertEquals(chunk,new ChunkPos(corner));
            assertEquals(turned.origin().getY() >> 4,corner.getY() >> 4);
        }
    }

}
