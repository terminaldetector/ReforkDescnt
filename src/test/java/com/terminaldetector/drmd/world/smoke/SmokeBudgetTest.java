package com.terminaldetector.drmd.world.smoke;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SmokeBudgetTest {
    private static final Vec3d ORIGIN = new Vec3d(0, 80, 0);

    @Test
    void sustainedTrailsAreBoundedAndCannotEvictAnExplosion() {
        var clouds = new SmokeSystem.Clouds();
        clouds.emit(0, ORIGIN, SmokeSystem.Source.TNT, 6, .8f, 120, Vec3d.ZERO);
        for (int tick = 0; tick < 20; tick++) {
            for (int i = 0; i < 2000; i++) {
                clouds.emit(tick, ORIGIN.add(4 + i % SmokeSystem.Clouds.PUFFS_PER_TICK, 0, 0), SmokeSystem.Source.BOMB_TRAIL, .6f, .4f, 40, Vec3d.ZERO);
            }
            if (tick == 0) assertEquals(1 + SmokeSystem.Clouds.PUFFS_PER_TICK, clouds.size());
            clouds.tick();
        }
        assertEquals(1 + SmokeSystem.Clouds.MAX_PUFFS, clouds.size());
        assertEquals(SmokeSystem.MAX_VISIBLE, clouds.visible(ORIGIN).size());
        assertEquals(1, clouds.visible(ORIGIN).getFirst().id());
    }

    @Test
    void overlappingCosmeticTrailsShareTheBirthTickButDivergingMotionsAndConcealmentRemainIndependent() {
        var clouds = new SmokeSystem.Clouds();
        for (int i = 0; i < 2000; i++) {
            var origin = ORIGIN.add((i % 5) * .05, 0, 0);
            clouds.emit(0, origin, SmokeSystem.Source.BOMB_TRAIL, .6f, .4f, 40, null);
        }
        assertEquals(1, clouds.size());
        clouds.emit(0, ORIGIN, SmokeSystem.Source.BOMB_TRAIL, .6f, .4f, 40, new Vec3d(.4, 0, 0));
        clouds.emit(0, ORIGIN, SmokeSystem.Source.FIRE, 1, .4f, 40, null);
        clouds.emit(0, ORIGIN, SmokeSystem.Source.FIRE, 1, .4f, 40, null);
        clouds.emit(1, ORIGIN, SmokeSystem.Source.BOMB_TRAIL, .6f, .4f, 40, null);
        assertEquals(5, clouds.size());
        assertTrue(clouds.obscures(ORIGIN.add(-4, 0, 0), ORIGIN.add(4, 0, 0)));
    }

    @Test
    void onlyVisibleLocalSmokeIsSentAndExpiredSmokeDisappears() {
        var clouds = new SmokeSystem.Clouds();
        var anotherWorld = new SmokeSystem.Clouds();
        clouds.emit(0, ORIGIN, SmokeSystem.Source.ENGINE, .4f, .4f, 2, Vec3d.ZERO);
        clouds.emit(0, ORIGIN.add(0, 250, 0), SmokeSystem.Source.INDUSTRIAL, .7f, .6f, 40, Vec3d.ZERO);
        assertEquals(1, clouds.visible(ORIGIN).size());
        assertTrue(anotherWorld.visible(ORIGIN).isEmpty());
        clouds.tick();
        assertEquals(1, clouds.visible(ORIGIN).size());
        clouds.tick();
        assertTrue(clouds.visible(ORIGIN).isEmpty());
        assertEquals(1, clouds.size());
        clouds.emit(3, ORIGIN, SmokeSystem.Source.ENGINE, .4f, .4f, 30, Vec3d.ZERO);
        assertEquals(3, clouds.visible(ORIGIN).getFirst().id());
    }

    @Test
    void denseSmokeConcealsOnlyTheIntersectedSightSegment() {
        var clouds = new SmokeSystem.Clouds();
        Vec3d below = ORIGIN.add(0, -10, 0);
        Vec3d above = ORIGIN.add(0, 10, 0);
        assertFalse(clouds.obscures(below, above));
        clouds.emit(0, ORIGIN, SmokeSystem.Source.TNT, 4, .8f, 30, Vec3d.ZERO);
        assertTrue(clouds.obscures(below, above));
        assertTrue(clouds.obscures(above, below));
        assertFalse(clouds.obscures(below.add(3, 0, 0), above.add(3, 0, 0)));
        assertFalse(clouds.obscures(below, ORIGIN.add(0, -3, 0)));
        assertFalse(clouds.obscures(ORIGIN.add(0, -1, 0), ORIGIN.add(0, 1, 0)));
        for (int tick = 0; tick < 20; tick++) clouds.tick();
        assertEquals(1, clouds.size());
        assertFalse(clouds.obscures(below, above));
    }

    @Test
    void visibilityCombinesConcealingSourcesAndIgnoresDecorativePuffs() {
        var clouds = new SmokeSystem.Clouds();
        Vec3d from = ORIGIN.add(-10, 0, 0);
        Vec3d to = ORIGIN.add(10, 0, 0);
        for (var source : new SmokeSystem.Source[]{SmokeSystem.Source.ENGINE, SmokeSystem.Source.BOMB_TRAIL, SmokeSystem.Source.STEAM}) {
            clouds.emit(0, ORIGIN, source, 3, .8f, 60, Vec3d.ZERO);
        }
        assertFalse(clouds.obscures(from, to));
        assertTrue(clouds.visible(ORIGIN).stream().noneMatch(SmokeSystem.Sample::conceals));
        clouds.emit(0, ORIGIN, SmokeSystem.Source.TNT, 3, .4f, 60, Vec3d.ZERO);
        assertFalse(clouds.obscures(from, to));
        clouds.emit(0, ORIGIN, SmokeSystem.Source.FIRE, 3, .4f, 60, Vec3d.ZERO);
        assertTrue(clouds.obscures(from, to));
        assertEquals(2, clouds.visible(ORIGIN).stream().filter(SmokeSystem.Sample::conceals).count());
    }

    @Test
    void nearestSelectionIsStableAcrossViewersAndRecyclingCannotMutateQueuedSamples() {
        var clouds = new SmokeSystem.Clouds();
        for (int i = 0; i < 72; i++) {
            clouds.emit(i, ORIGIN.add(71 - i, 0, 0), SmokeSystem.Source.FIRE, 4, .5f, 1, null);
        }
        clouds.emit(73, ORIGIN.add(23, 0, 0), SmokeSystem.Source.TNT, 4, .5f, 1, null);
        var first = clouds.visible(ORIGIN);
        assertEquals(24, first.size());
        assertEquals(72, first.getFirst().id());
        assertEquals(73, first.getLast().id(), "Plume wins a tie at the cutoff");
        assertEquals(1, clouds.visible(ORIGIN.add(71, 0, 0)).getFirst().id());
        clouds.tick();
        assertEquals(0, clouds.size());
        clouds.emit(74, ORIGIN.add(8, 0, 0), SmokeSystem.Source.ENGINE, 2, .3f, 40, null);
        assertEquals(74, clouds.visible(ORIGIN).getFirst().id());
        assertEquals(72, first.getFirst().id());
        assertEquals(ORIGIN, first.getFirst().position());
        assertTrue(first.getFirst().conceals());
    }

    @Test
    void coverFollowsWindAndCosmeticEvictionEvenBetweenTicks() {
        var clouds = new SmokeSystem.Clouds();
        Vec3d from = ORIGIN.add(0, -5, 0), to = ORIGIN.add(0, 5, 0);
        clouds.emit(0, ORIGIN, SmokeSystem.Source.FIRE, 2, .8f, 80, new Vec3d(10, 0, 0));
        assertTrue(clouds.obscures(from, to));
        assertFalse(clouds.obscures(from.add(10,0,0), to.add(10,0,0)));
        clouds.tick();
        assertFalse(clouds.obscures(from, to));
        assertTrue(clouds.obscures(from.add(10,0,0), to.add(10,0,0)));
        for (int i = 1; i <= SmokeSystem.Clouds.MAX_PUFFS; ++i) {
            clouds.emit(i, ORIGIN.add(i,0,0), SmokeSystem.Source.ENGINE, 3, 1, 80, Vec3d.ZERO);
        }
        assertFalse(clouds.obscures(from.add(10,0,0), to.add(10,0,0)));
        clouds.emit(80, ORIGIN, SmokeSystem.Source.FIRE, 2, .8f, 80, Vec3d.ZERO);
        assertTrue(clouds.obscures(from, to));
    }
}
