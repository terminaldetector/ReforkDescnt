package com.terminaldetector.drmd.world.enclave;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EnclaveSupplyTest {
    private final UUID first = UUID.randomUUID(), second = UUID.randomUUID();

    private static EnclaveSite site(int x, int z, int tech, int resources) {
        var nbt = new NbtCompound();
        nbt.putInt("x", x);
        nbt.putInt("z", z);
        nbt.putInt("tech", tech);
        nbt.putInt("res", resources);
        return EnclaveSite.load(nbt);
    }

    @Test void sharedCellDoesNotOverlapAcrossZeroOrNegativeBoundaries() {
        long key = EnclaveSupply.cell(new BlockPos(-384, 80000, -1));
        assertEquals(key, EnclaveSupply.cell(new BlockPos(-1, -28000, -384)));
        assertNotEquals(key, EnclaveSupply.cell(new BlockPos(0, 0, -1)));
        assertNotEquals(key, EnclaveSupply.cell(new BlockPos(-385, 0, -1)));
        assertNotEquals(key, EnclaveSupply.cell(new BlockPos(-1, 0, 0)));
        assertNotEquals(key, EnclaveSupply.cell(new BlockPos(-1, 0, -385)));
    }

    @Test void sharedWorkshopCannotOversellAndReloadDoesNotRefreshIt() {
        var memory = new FactionMemory();
        var a = site(0, 12, 0, 1);
        var b = site(383, 383, 0, 1);
        var neighbor = site(384, 12, 0, 1);
        assertEquals(2, memory.stock(a));
        assertFalse(memory.exchangeKit(a, first, 11, true));
        assertTrue(memory.exchangeKit(a, first, 11, false));
        assertFalse(memory.exchangeKit(b, first, 11, false));
        assertFalse(memory.exchangeKit(a, first, 11, true));
        assertEquals(1, memory.stock(b));
        assertTrue(memory.exchangeKit(b, second, 11, false));
        assertFalse(memory.exchangeKit(a, first, 12, false));
        assertEquals(2, memory.stock(neighbor));
        var saved = memory.writeNbt(new NbtCompound(), null);
        var loaded = FactionMemory.fromNbt(saved, null);
        assertEquals(0, loaded.stock(b));
        assertTrue(loaded.exchangeKit(b, first, 14, true));
        assertEquals(1, loaded.stock(a));
        assertFalse(loaded.exchangeKit(a, first, 15, true));
        assertEquals(1, loaded.stock(a));
        assertTrue(loaded.exchangeKit(a, first, 19, true));
        assertFalse(loaded.exchangeKit(a, second, 19, true));
        assertFalse(loaded.writeNbt(saved, null).contains("repairStock"));
    }

    @Test void stackedDistrictsKeepIndependentStockAndResidentReceipts() {
        var memory=new FactionMemory();
        var upper=EnclaveSite.settlement(51,new BlockPos(408,-1200,68),2);
        var lower=EnclaveSite.settlement(51,new BlockPos(408,-120000,68),6);
        assertTrue(memory.exchangeKit(lower,first,42,false));
        memory.recordArrival(13);
        var loaded=FactionMemory.fromNbt(memory.writeNbt(new NbtCompound(),null),null);
        assertEquals(EnclaveSupply.capacity(upper),loaded.stock(upper));
        assertEquals(EnclaveSupply.capacity(lower)-1,loaded.stock(EnclaveSite.load(lower.save())));
        assertTrue(loaded.arrived(13));
        assertFalse(loaded.arrived(5));
    }

    @Test void delayedDuplicatesDoNotChargeTwiceOrBlockOtherPilotsAcrossTickWrap() {
        var memory = new FactionMemory();
        var camp = site(11, 21, 1, 2);
        int now = Integer.MAX_VALUE - 2;
        assertTrue(memory.exchangeKit(camp, first, now, false));
        for (int i = 0; i <= 4; i++) {
            assertFalse(memory.exchangeKit(camp, first, now + i, false));
            assertFalse(memory.exchangeKit(camp, first, now + i, true));
        }
        assertEquals(4, memory.stock(camp));
        assertTrue(memory.exchangeKit(camp, second, now + 4, false));
        assertTrue(memory.exchangeKit(camp, first, now + 5, false));
        assertEquals(2, memory.stock(camp));
        assertTrue(memory.exchangeKit(camp, first, now + 22, true));
        assertEquals(3, memory.stock(camp));
    }

    @Test void priorSavesStartFullAndInvalidCountsCannotCreateSupply() {
        var site = site(0, 90, 3, 3);
        var poor = site(0, 480, 3, 0);
        var memory = FactionMemory.fromNbt(new NbtCompound(), null);
        assertEquals(9, memory.stock(site));
        assertEquals(0, memory.stock(poor));
        assertFalse(memory.exchangeKit(poor, first, 1, true));
        memory.addRep(first, EnclaveOrigin.MINERS, 3);
        assertTrue(memory.exchangeKit(site, first, 1, false));
        var saved = memory.writeNbt(new NbtCompound(), null);
        saved.getCompound("repairStock").putInt("0", Integer.MAX_VALUE);
        saved.getCompound("repairStock").putString("unknown", "bad");
        var loaded = FactionMemory.fromNbt(saved, null);
        assertEquals(0, loaded.stock(site));
        assertEquals(3, loaded.getRep(first, EnclaveOrigin.MINERS));
    }
}
