package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.DescentPlayerData;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SubspacePhaseTest {
    @Test void progressIsPersonalAndSurvivesSaveAndReload() {
        var pilot = new DescentPlayerData();
        var other = new DescentPlayerData();
        assertEquals(0, pilot.subspacePhase());
        pilot.setSubspacePhase(100);
        var save = new NbtCompound();
        pilot.writeNbt(save);
        assertEquals(0, other.subspacePhase());
        var reloaded = new DescentPlayerData();
        reloaded.readNbt(save);
        assertEquals(100, reloaded.subspacePhase());
        reloaded.setSubspacePhase(0);
        reloaded.writeNbt(save);
        assertFalse(save.getCompound("DrmdData").contains("subspacePhase"));
        pilot.readNbt(save);
        assertEquals(0, pilot.subspacePhase());
    }

    @Test void invalidOrMissingValuesCannotActivateSkyEffects() {
        var pilot = new DescentPlayerData();
        pilot.setSubspacePhase(37);
        assertThrows(IllegalArgumentException.class, () -> pilot.setSubspacePhase(-1));
        assertThrows(IllegalArgumentException.class, () -> pilot.setSubspacePhase(101));
        assertEquals(37, pilot.subspacePhase());
        var save = new NbtCompound();
        pilot.writeNbt(save);
        save.getCompound("DrmdData").putByte("subspacePhase", (byte)127);
        pilot.readNbt(save);
        assertEquals(0, pilot.subspacePhase());
        pilot.setSubspacePhase(14);
        pilot.readNbt(new NbtCompound());
        assertEquals(0, pilot.subspacePhase());
    }
}
