package com.terminaldetector.drmd.world.enclave;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.terminaldetector.drmd.world.enclave.WorkshopLog.Bus;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopLogTest {
    @Test void controlPowerStockAndOneTimeCreditSurviveReloadAndUnknownCubes() {
        var memory=new FactionMemory();
        var desk=EnclaveSite.workshop(42,new BlockPos(-3818,13,420));
        var pilot=UUID.randomUUID();
        var log=memory.workshop;
        assertTrue(log.observe(Bus.REMOTE,true,10));
        assertTrue(log.operating());
        assertFalse(log.commission(pilot));
        assertTrue(log.observe(Bus.LOCAL,false,11));
        assertFalse(log.commission(pilot));
        assertTrue(log.observe(Bus.LOCAL,true,12));
        assertTrue(log.commission(pilot));
        assertTrue(memory.exchangeKit(desk,pilot,13,false));
        var restored=FactionMemory.fromNbt(memory.writeNbt(new NbtCompound(),null),null);
        assertEquals(8,restored.stock(desk));
        var again=restored.workshop;
        assertFalse(again.observe(Bus.UNKNOWN,false,14));
        assertTrue(again.local());
        assertEquals(3,again.revision());
        assertTrue(again.observe(Bus.CUT,true,15));
        assertFalse(again.operating());
        assertTrue(again.observe(Bus.LOCAL,true,16));
        assertFalse(again.commission(pilot));
        assertTrue(again.commission(UUID.randomUUID()));
        var corrupt=again.write();
        corrupt.remove("receipts");
        var frozen=WorkshopLog.read(corrupt);
        assertFalse(frozen.observe(Bus.LOCAL,true,17));
        assertFalse(frozen.commission(pilot));
        assertEquals(corrupt,frozen.write());
    }
}
