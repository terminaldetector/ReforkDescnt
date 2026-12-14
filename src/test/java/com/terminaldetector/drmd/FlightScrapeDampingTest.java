package com.terminaldetector.drmd;

import com.terminaldetector.drmd.flight.FlightMotionStep;
import com.terminaldetector.drmd.world.micro.TerrainClassifier.Zone;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Entity.move removes blocked axes before damping the surviving tangent. */
class FlightScrapeDampingTest {
    private static final Vec3d TANGENT = new Vec3d(0,0,1);
    private static final double SCRAPE_KEEP_CUBIC = FlightMotionStep.scrape(TANGENT,Zone.CUBIC).z;
    private static final double SCRAPE_KEEP_SMOOTH = FlightMotionStep.scrape(TANGENT,Zone.SMOOTH).z;

	@Test
	@DisplayName("ten consecutive grazes against a structure leave about 22% of speed — the reported discomfort")
	void cubicCompoundsSteeply() {
		assertEquals(0.221, Math.pow(SCRAPE_KEEP_CUBIC, 10), 0.001);
	}

	@Test
	@DisplayName("the same ten grazes against natural terrain leave about 60% of speed")
	void smoothCompoundsGently() {
		assertEquals(0.599, Math.pow(SCRAPE_KEEP_SMOOTH, 10), 0.001);
	}

	@Test
	@DisplayName("SMOOTH retains more speed than CUBIC after any number of grazes, not just at ten")
	void smoothNeverCompoundsWorseThanCubic() {
		for (int grazes = 1; grazes <= 30; grazes++) {
			double cubic = Math.pow(SCRAPE_KEEP_CUBIC, grazes);
			double smooth = Math.pow(SCRAPE_KEEP_SMOOTH, grazes);
			assertTrue(smooth > cubic,
					"at " + grazes + " grazes, SMOOTH (" + smooth + ") should retain more speed than CUBIC ("
							+ cubic + ")");
		}
	}

	@Test
	@DisplayName("the split is real — SMOOTH keeps strictly more speed per graze than CUBIC")
	void singleGrazeAlreadyDiffers() {
		assertTrue(SCRAPE_KEEP_SMOOTH > SCRAPE_KEEP_CUBIC);
	}
}
