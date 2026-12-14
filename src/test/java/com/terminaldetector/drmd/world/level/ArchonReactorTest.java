package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.world.end.EndReactorState.Phase;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArchonReactorTest {
    private static final Vec3d RELAY_A = new Vec3d(2048.5, 38112.5, 22.5);

    @Test
    void fieldRequiresAnObservedEmitterAndANewBlockCannotReviveASeveredRelay() {
        var state = new ArchonReactor.State();
        state.observe(0, false, 1);
        assertEquals(0, state.field(RELAY_A));
        state.observe(0, true, 2);
        assertEquals(1, state.field(RELAY_A), 1e-8);
        assertEquals(.5, state.field(RELAY_A.add(96, 0, 0)), 1e-8);
        assertEquals(0, state.field(RELAY_A.add(0, 192, 0)));
        state.observe(0, false, 3);
        state.observe(0, true, 4);
        assertEquals(0, state.field(RELAY_A));
        assertEquals(Phase.SHIELDED, state.phase());
        state.sever(1, 5);
        state.sever(2, 6);
        assertEquals(Phase.EXPOSED, state.phase());
    }

    @Test
    void realCoreBreachHasOneClockAndSurvivesReloadPartwayThroughEvacuation() {
        var state = new ArchonReactor.State();
        state.sever(3, 500);
        state.sever(3, 599);
        assertEquals(Phase.CRITICAL, state.phase());
        state.hatch = 192;
        var restored = ArchonReactor.State.read(state.writeNbt(new NbtCompound(), null), null);
        assertEquals(192, restored.hatch);
        assertEquals(300, restored.remaining(800));
        restored.advance(1099);
        assertEquals(Phase.CRITICAL, restored.phase());
        restored.advance(1100);
        assertEquals(Phase.DEFEATED, restored.phase());
        var finalState = ArchonReactor.State.read(restored.writeNbt(new NbtCompound(), null), null);
        assertEquals(Phase.DEFEATED, finalState.phase());
        assertEquals(0, finalState.field(RELAY_A));
        assertNull(state.failure(42,PlanetScale.LIGHT));
        assertEquals(1100,finalState.failure(42,PlanetScale.LIGHT).tick());
        assertEquals(restored.failure(42,PlanetScale.LIGHT), finalState.failure(42,PlanetScale.LIGHT));
    }

    @Test
    void olderFinalesStartWithAllSitesPendingAndCompletedFracturesSurviveReload() {
        var state = new ArchonReactor.State();
        state.sever(3, 10);
        state.advance(610);
        var legacy = state.writeNbt(new NbtCompound(), null);
        assertFalse(legacy.contains("shellMask"));
        var restored = ArchonReactor.State.read(legacy, null);
        assertEquals(0, restored.shellMask);
        restored.shellMask = (1 << 2) | (1 << 7);
        var saved = restored.writeNbt(new NbtCompound(), null);
        assertEquals(restored.shellMask, ArchonReactor.State.read(saved, null).shellMask);
        saved.putInt("shellMask", 1 << 22);
        var future = ArchonReactor.State.read(saved, null);
        assertFalse(future.writable());
        assertEquals(saved, future.writeNbt(new NbtCompound(), null));
    }

    @Test
    void unknownSaveCannotEmitOrStartABreach() {
        var opaque = new NbtCompound();
        opaque.putInt("schema", 3);
        opaque.putString("future", "intact");
        var state = ArchonReactor.State.read(opaque, null);
        state.sever(3, 10);
        assertFalse(state.writable());
        assertEquals(opaque, state.writeNbt(new NbtCompound(), null));
        assertEquals(0, state.field(RELAY_A));
    }

    @Test
    void allAssignedNodesBelongToNativeServiceWallsAndTheHatchHasRealClearSpaceAtBothEnds() {
        for (int[] p : new int[][]{{2048,38112,22},{2070,38960,0},{2026,39856,0},{2048,45064,98}}) {
            assertTrue(ArchonReactor.nodeAt(p[0],p[1],p[2]) >= 0);
            assertTrue(ArchonMoon.routeWall(p[0],p[1],p[2]) > 0);
        }
        assertTrue(ArchonMoon.routeWall(2080, 45088, 88) < 0);
        assertTrue(ArchonReactor.hatchCell(2080, 45088, 100));
        assertTrue(ArchonMoon.coreDensity(2080, 45088, 129) < 0);
    }
}
