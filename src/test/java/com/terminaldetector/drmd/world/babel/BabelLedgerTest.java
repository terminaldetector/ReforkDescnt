package com.terminaldetector.drmd.world.babel;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BabelLedgerTest {
    private static final UUID ANA = new UUID(1, 1), BEN = new UUID(2, 2), CY = new UUID(3, 3);

    private static BabelLedger reload(BabelLedger original) throws IOException {
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompound(original.write(), new DataOutputStream(bytes));
        var loaded = new BabelLedger();
        loaded.read(NbtIo.readCompound(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
        assertEquals(original.write(), loaded.write());
        return loaded;
    }

    @Test void journalQueriesAndRepeatedEventsDoNotMutateOrGrantKnowledge() throws IOException {
        var ledger = reload(new BabelLedger());
        assertTrue(ledger.available());
        assertFalse(ledger.missing());
        assertFalse(ledger.powered());
        assertTrue(ledger.canRepair(ANA));
        assertFalse(ledger.canService(ANA));
        assertFalse(ledger.seen(ANA) || ledger.informed(ANA) || ledger.repaired(ANA) || ledger.claimed(ANA));
        assertFalse(ledger.claim(ANA));
        assertFalse(ledger.service(ANA));
        assertFalse(ledger.disable(false));
        assertFalse(ledger.repair(null));
        assertEquals(0, ledger.revision());
        assertTrue(ledger.observe(ANA));
        assertFalse(ledger.observe(ANA));
        assertTrue(ledger.inform(BEN));
        assertFalse(ledger.inform(BEN));
        assertEquals(2, ledger.revision());
        ledger = reload(ledger);
        assertTrue(ledger.seen(ANA));
        assertFalse(ledger.informed(ANA));
        assertTrue(ledger.informed(BEN));
        assertFalse(ledger.seen(BEN));
        assertFalse(ledger.powered());
    }

    @Test void earlierRepairCountsButOnlyItsAuthorCanClaimOnce() throws IOException {
        var ledger = new BabelLedger();
        assertTrue(ledger.repair(ANA));
        assertEquals(1, ledger.revision());
        assertFalse(ledger.repair(BEN));
        assertFalse(ledger.informed(ANA));
        assertFalse(ledger.claim(ANA));
        assertTrue(ledger.inform(BEN));
        assertFalse(ledger.claim(BEN));
        ledger = reload(ledger);
        assertTrue(ledger.inform(ANA));
        assertTrue(ledger.disable(false));
        assertFalse(ledger.claim(ANA));
        assertTrue(ledger.repair(BEN));
        assertTrue(ledger.claim(ANA));
        assertTrue(ledger.claim(BEN));
        assertFalse(ledger.claim(ANA));
        assertEquals(7, ledger.revision());
        assertTrue(ledger.disable(false));
        assertTrue(ledger.repair(ANA));
        ledger = reload(ledger);
        assertTrue(ledger.powered());
        assertTrue(ledger.claimed(ANA));
        assertTrue(ledger.claimed(BEN));
        assertFalse(ledger.claim(ANA));
        assertFalse(ledger.claim(BEN));
        assertEquals(9, ledger.revision());
    }

    @Test void otherPlayersCanServiceTheLiveRelayOnceWithoutAnOutage() throws IOException {
        var ledger = new BabelLedger();
        assertTrue(ledger.repair(ANA));
        assertFalse(ledger.canService(ANA));
        assertFalse(ledger.service(ANA));
        assertFalse(ledger.canRepair(BEN));
        assertTrue(ledger.canService(BEN));
        assertTrue(ledger.service(BEN));
        assertFalse(ledger.service(BEN));
        assertEquals(2, ledger.revision());
        ledger = reload(ledger);
        assertTrue(ledger.powered());
        assertTrue(ledger.repaired(BEN));
        assertFalse(ledger.canService(BEN));
        assertFalse(ledger.claim(BEN));
        assertTrue(ledger.inform(BEN));
        assertTrue(ledger.claim(BEN));
        assertFalse(ledger.claimed(ANA));
        assertTrue(ledger.canService(CY));
    }

    @Test void onlyPhysicalReplacementAllowsRepairOfMissingRelay() throws IOException {
        var ledger = new BabelLedger();
        ledger.repair(ANA);
        assertTrue(ledger.disable(true));
        ledger = reload(ledger);
        assertTrue(ledger.missing());
        assertFalse(ledger.disable(true));
        assertFalse(ledger.powered());
        assertTrue(ledger.inform(ANA));
        assertTrue(ledger.observe(BEN));
        assertFalse(ledger.canRepair(BEN));
        assertFalse(ledger.canService(BEN));
        assertFalse(ledger.repair(BEN));
        assertFalse(ledger.service(BEN));
        assertFalse(ledger.claim(ANA));
        assertTrue(ledger.missing());
        assertTrue(ledger.disable(false));
        assertFalse(ledger.missing());
        assertFalse(ledger.powered());
        assertTrue(ledger.repair(BEN));
        assertTrue(ledger.claim(ANA));
    }

    @Test void restoringSnapshotReplacesAllChangesAndDoesNotAliasNbt() {
        var ledger = new BabelLedger();
        ledger.inform(ANA);
        var before = ledger.write();
        ledger.repair(ANA);
        ledger.service(BEN);
        ledger.read(before);
        assertEquals(1, ledger.revision());
        assertFalse(ledger.powered());
        assertFalse(ledger.repaired(BEN));
        assertFalse(ledger.repaired(ANA));
        before.getCompound("players").remove(ANA.toString());
        assertTrue(ledger.informed(ANA));
        assertTrue(ledger.repair(BEN));
    }

    @Test void unavailableSavesCannotResetClaimsOrBeOverwritten() {
        var ledger = new BabelLedger();
        ledger.repair(ANA);
        ledger.inform(ANA);
        ledger.claim(ANA);
        var good = ledger.write();
        var future = good.copy();
        future.putInt("schema", 2);
        var truncated = good.copy();
        truncated.getCompound("players").remove(ANA.toString());
        var forgotten = good.copy();
        forgotten.getCompound("players").putByte(ANA.toString(), (byte) 6);
        var claimOnly = good.copy();
        claimOnly.getCompound("players").putByte(ANA.toString(), (byte) 8);
        var badId = good.copy();
        badId.getCompound("players").remove(ANA.toString());
        badId.getCompound("players").putByte("x".repeat(36), (byte) 14);
        var badType = good.copy();
        badType.getCompound("players").putInt(ANA.toString(), 14);
        var badRevision = good.copy();
        badRevision.putLong("revision", -1);
        for (var bad : new NbtCompound[]{new NbtCompound(), future, truncated, forgotten, claimOnly,
                badId, badType, badRevision}) {
            var original = bad.copy();
            ledger.read(bad);
            bad.putString("changed", "after load");
            assertFalse(ledger.available());
            assertFalse(ledger.inform(ANA) || ledger.observe(ANA) || ledger.repair(ANA));
            assertFalse(ledger.service(BEN) || ledger.disable(true) || ledger.claim(ANA));
            ledger.write().remove("schema");
            assertEquals(original, ledger.write());
            ledger.read(good);
            assertTrue(ledger.available());
            assertTrue(ledger.claimed(ANA));
            assertFalse(ledger.claim(ANA));
        }
    }

    @Test void capacityNeverEvictsClaimsOrBlocksExistingParticipants() throws IOException {
        var ledger = new BabelLedger();
        ledger.inform(ANA);
        ledger.repair(ANA);
        ledger.claim(ANA);
        ledger.observe(BEN);
        for (int i = 2; i < BabelLedger.MAX_PLAYERS; ++i) assertTrue(ledger.observe(new UUID(0, i)));
        ledger = reload(ledger);
        assertFalse(ledger.observe(CY));
        assertFalse(ledger.service(CY));
        assertTrue(ledger.disable(false));
        assertFalse(ledger.repair(CY));
        assertTrue(ledger.canRepair(BEN));
        assertTrue(ledger.repair(BEN));
        assertTrue(ledger.inform(BEN));
        assertTrue(ledger.claim(BEN));
        assertTrue(ledger.claimed(ANA));
        assertFalse(ledger.claim(ANA));
    }
}
