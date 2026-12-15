package com.terminaldetector.drmd.energy;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.MegaBeamFire;
import com.terminaldetector.drmd.weapon.registry.WeaponDef;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ModuleEnergyTest {
    @Test
    void sixMixedActivationsDrawFromOnePoolAndNoEnergyIsBorrowed() {
        var pilot = new DescentPlayerData();
        pilot.setEnergy(60f);
        float[] bill = {2.5f, 26f, 2f, 0f, 6f, 12f};
        int[] effects = {0};
        for (float cost : bill) {
            assertTrue(ModuleEnergy.activate(pilot, cost, () -> {
                effects[0]++;
                return true;
            }));
        }
        assertEquals(6, effects[0]);
        assertEquals(11.5f, pilot.getEnergy());
        assertFalse(ModuleEnergy.activate(pilot, 12, () -> fail("Too little energy")));
        assertEquals(11.5f, pilot.getEnergy());
        assertTrue(ModuleEnergy.activate(pilot, 11.5f, () -> true));
        assertEquals(0f, pilot.getEnergy());
        assertTrue(ModuleEnergy.activate(pilot, 0f, () -> true));
    }

    @Test
    void failedPulseReturnsItsOwnCostOnly() {
        var pilot = new DescentPlayerData();
        pilot.setEnergy(20);
        assertFalse(ModuleEnergy.activate(pilot, ModuleEnergy.TUNNEL_PULSE, () -> false));
        assertEquals(20f, pilot.getEnergy());
        assertFalse(ModuleEnergy.activate(pilot, 12, () -> {
            assertEquals(8f, pilot.getEnergy());
            assertTrue(ModuleEnergy.activate(pilot, 2f, () -> true));
            return false;
        }));
        assertEquals(18f, pilot.getEnergy());
    }

    @Test
    void burstUsesLiveCooldownAndSustainUsesPulseTicks() {
        var def = new WeaponDef("test", "Test", "laser", 2.5f, .07f, 0, 0, 0, 0, 0, DamageClass.ENERGY, "laser_pulse");
        var tap = ModuleEnergy.Budget.repeating(ModuleEnergy.tapCost(def, null), ModuleEnergy.cooldownTicks(def));
        assertEquals(2.5f, tap.burst());
        assertEquals(50f, tap.perSecond());
        var beam = ModuleEnergy.Budget.repeating(MegaBeamFire.TICK_ENERGY, ModuleEnergy.BEAM_INTERVAL);
        assertEquals(45f, beam.perSecond());
        assertEquals(20f, ModuleEnergy.Budget.repeating(ModuleEnergy.TUNNEL_PULSE, ModuleEnergy.TUNNEL_INTERVAL).perSecond());
    }

    @Test
    void pairedCopiesShareAnActivationButIndependentHeldToolsEachDraw() {
        assertTrue(ModuleEnergy.sharesActivation(0, 4, true));
        assertTrue(ModuleEnergy.sharesActivation(1, 5, true));
        assertFalse(ModuleEnergy.sharesActivation(0, 1, true));
        assertFalse(ModuleEnergy.sharesActivation(0, 5, true));
        assertTrue(ModuleEnergy.sharesActivation(0, 5, false));
    }

    @Test
    void regenerationEstimateMatchesActualTwentyTicksForAllPresets() {
        for (var preset : EnergyPreset.values()) {
            var pilot = new DescentPlayerData();
            EnergySystem.setPreset(pilot, preset);
            pilot.setEnergy(0f);
            for (int tick = 0; tick < 20; tick++) EnergySystem.regenTick(null, pilot);
            assertEquals(ModuleEnergy.regen(preset.id), pilot.getEnergy(), 1e-5f);
        }
    }

    @Test
    void invalidCostsDoNotPoisonTheNextBank() {
        var pilot = new DescentPlayerData();
        pilot.setEnergy(20);
        for (float invalid : new float[]{-1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertFalse(ModuleEnergy.activate(pilot, invalid, () -> fail("Invalid quote")));
        }
        assertEquals(20f, pilot.getEnergy());
    }
}
