package com.terminaldetector.drmd.client.render.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChipPressureTest {
    private static void check(ChipBudget budget, int births, int contacts) {
        int spawned = 0, colliding = 0;
        for (int i = 0; i < 10000; ++i) {
            spawned += budget.claim(-2L, 1, 16, 128, spawned);
            if (budget.allowContact(1, 16, colliding, false)) ++colliding;
        }
        assertEquals(births, spawned);
        assertEquals(contacts, colliding);
        assertFalse(budget.allowContact(1, 16, 0, true));
        assertFalse(budget.allowContact(64.001, 16, 0, false));
    }

    @Test void floodsAndFramePressureReduceLiveContactAndBirthBudgetsWithoutChattering() {
        var b = new ChipBudget();
        b.beginTick(0, 1);
        check(b, 16, 16);
        b.beginTick(100, 8);
        check(b, 8, 4);
        b.beginTick(18, 1);
        check(b, 4, 2);
        for (int i = 0; i < 7; i++) {
            b.beginTick(60, 1);
            check(b, 4, 2);
        }
        b.beginTick(28, 1);
        check(b, 8, 4);
        b.beginTick();
        check(b, 16, 16);
    }

    @Test void impulsesAvoidSurvivingFacesAcrossEveryQuarterAndNeverWrapAtEdges() {
        for (int index = 0; index < 64; index++) {
            for (int stride : new int[]{1, 4, 16}) {
                int q = index / stride & 3;
                for (double jitter : new double[]{-.05, 0, .05}) {
                    long neg = 1L << (index - stride);
                    long pos = 1L << (index + stride);
                    if (q > 0) assertTrue(ChipBudget.impulse(neg, index, stride, jitter) > 0);
                    if (q < 3) assertTrue(ChipBudget.impulse(pos, index, stride, jitter) < 0);
                    double directed = ChipBudget.impulse(neg | pos, index, stride, jitter);
                    if (q == 0) assertTrue(directed < 0);
                    else if (q == 3) assertTrue(directed > 0);
                    else assertEquals(0, directed);
                }
            }
        }
    }
}
