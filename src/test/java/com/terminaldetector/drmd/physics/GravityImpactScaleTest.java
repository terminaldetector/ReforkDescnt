package com.terminaldetector.drmd.physics;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GravityImpactScaleTest {
    @Test void slowOrNonFiniteHitsAreHarmless() {
        assertEquals(0,GravityImpactScale.of(300,2,7).damage());
        assertEquals(0,GravityImpactScale.of(3,Double.NaN,30).chip());
        assertEquals(0,GravityImpactScale.of(2,1,Double.POSITIVE_INFINITY).damage());
    }
    @Test void strongerImpactsScaleAndSaturate() {
        var base=GravityImpactScale.of(1,1,18);
        assertTrue(base.chip()>0);
        assertTrue(base.damage()<GravityImpactScale.of(3,1,18).damage());
        assertTrue(base.damage()<GravityImpactScale.of(1,2,18).damage());
        assertTrue(base.damage()<GravityImpactScale.of(1,1,24).damage());
        assertEquals(new GravityImpactScale(48,40),GravityImpactScale.of(9999,99,9999));
    }
}
