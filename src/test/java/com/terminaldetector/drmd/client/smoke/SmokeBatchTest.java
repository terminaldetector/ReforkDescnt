package com.terminaldetector.drmd.client.smoke;

import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SmokeBatchTest {
    private static SmokeSystem.Sample sample(long id, double x, boolean conceals) {
        return new SmokeSystem.Sample(id, new Vec3d(x, 80070, 0), 2, .5f, 0x557799, conceals);
    }

    @Test
    void changedPriorityAndEarlySnapshotsRetainContinuityById() {
        var batch = new SmokeBatch();
        batch.replace(List.of(sample(303, 1, true), sample(900, 2, false)), 1);
        var slot = batch.get(0);
        batch.replace(List.of(sample(900, 8, false), sample(303, 5, true)), 1);
        assertFalse(batch.get(0).arriving);
        assertEquals(3, batch.get(1).worldX(.5f));
        batch.replace(List.of(sample(303, 7, true), sample(900, 13, false)), .5f);
        assertSame(slot, batch.get(0));
        assertEquals(3, batch.get(0).worldX(0));
        assertEquals(5, batch.get(1).worldX(0));
        assertEquals(.5f, batch.obscurity(new Vec3d(3, 80070, 0), 0));
        batch.clear();
        batch.replace(List.of(sample(303, 100, true)), .25f);
        assertTrue(batch.get(0).arriving);
        assertEquals(100, batch.get(0).worldX(0));
    }

    @Test
    void invalidSamplesAreDroppedAndDrawOrderNeverChangesSnapshotPriority() {
        var batch = new SmokeBatch();
        batch.replace(List.of(sample(1, Double.NaN, true), sample(2, 1, true),
                sample(3, 2, false), sample(4, 3, false), sample(3, 4, false)), 1);
        assertEquals(3, batch.size());
        assertEquals(4, batch.get(1).worldX(1));
        batch.beginDraw();
        for (int i = 0; i < 3; i++) batch.add(batch.get(i), i == 0 ? 1 : 2, 0, 0, 0, 1, 1);
        assertEquals(3, batch.puff(0).id);
        assertEquals(4, batch.puff(1).id);
        assertEquals(2, batch.puff(2).id);
        assertEquals(2, batch.get(0).id);
        batch.beginDraw();
        assertEquals(0, batch.drawCount());
        assertEquals(.5f, batch.obscurity(new Vec3d(1, 80070, 0), 1));
    }

    @Test void disabledSpritesSkipDecorationsButRetainSensorConcealment() {
        var batch = new SmokeBatch();
        batch.replace(List.of(sample(1, 1, false), sample(2, 1, true)), 1, false);
        assertEquals(1, batch.size());
        assertEquals(2, batch.get(0).id);
        assertEquals(.5f, batch.obscurity(new Vec3d(1, 80070, 0), 1));
        batch.replace(List.of(sample(1, 1, false)), 1, false);
        assertEquals(0, batch.size());
    }

    @Test void changingShapeAndFadeContinueFromTheRenderedState() {
        var batch = new SmokeBatch();
        var a = sample(1, 0, true);
        var b = new SmokeSystem.Sample(1, a.position(), 4, .25f, a.color(), true);
        batch.replace(List.of(a), 1);
        batch.replace(List.of(b), 1);
        assertEquals(3f, batch.get(0).radiusAt(.5f));
        assertEquals(.375f, batch.obscurity(a.position(), .5f));
        batch.replace(List.of(a), .5f);
        assertEquals(3f, batch.get(0).radiusAt(0));
        assertEquals(.375f, batch.get(0).densityAt(0));
        assertEquals(.5f, batch.obscurity(a.position(), 1));
    }
}
