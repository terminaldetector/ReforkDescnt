package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.BabelSync;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.terminaldetector.drmd.world.enclave.EnclaveReport.*;
import static org.junit.jupiter.api.Assertions.*;

class EnclaveReportTest {
    private static final BlockPos GATE=new BlockPos(-700,50000,20), CONTACT=new BlockPos(64,91,32);
    private static final UUID OWNER=UUID.randomUUID(),MESSENGER=UUID.randomUUID();

    private EnclaveReport gate(long tick) {
        return new EnclaveReport(Topic.EXPEDITION,"gate",GATE,CONTACT,EnclaveOrigin.MINERS,Role.CARTOGRAPHER,MESSENGER,tick);
    }

    @Test void personalNotesSurviveWithoutAReputationEntryAndDoNotMutateTheMissionLedger() {
        var memory=new FactionMemory();
        var version=memory.missions().mutationVersion();
        assertTrue(memory.recordReport(OWNER,gate(100)));
        assertFalse(memory.recordReport(OWNER,gate(900)));
        assertEquals(0,memory.getRep(OWNER,EnclaveOrigin.MINERS));
        assertEquals(version,memory.missions().mutationVersion());
        var saved=memory.writeNbt(new NbtCompound(),null);
        var next=FactionMemory.fromNbt(saved,null);
        assertEquals(gate(100),next.report(OWNER,Topic.EXPEDITION));
        assertNull(next.report(MESSENGER,Topic.EXPEDITION));
        assertNull(next.report(OWNER,Topic.BABEL));
        assertEquals(GATE,view(next,OWNER).expedition().target());
        assertEquals("cartographer",view(next,OWNER).expedition().role());
        assertNull(view(next,MESSENGER).expedition());
        assertEquals(0,next.getRep(OWNER,EnclaveOrigin.MINERS));
    }

    @Test void aNewAccountReplacesOnlyItsOwnRouteAndBrokenNotesRemainIsolated() {
        var memory=new FactionMemory();
        var relay=new EnclaveReport(Topic.BABEL,"relay",new BlockPos(-50,-10000,9),CONTACT,
                EnclaveOrigin.MINERS,Role.HERALD,null,42);
        memory.addRep(OWNER,EnclaveOrigin.MINERS,3);
        memory.recordReport(OWNER,relay);
        memory.recordReport(OWNER,gate(10));
        var updated=new EnclaveReport(Topic.EXPEDITION,"home",GATE,CONTACT,EnclaveOrigin.MINERS,Role.HERALD,null,50);
        assertTrue(memory.recordReport(OWNER,updated));
        assertEquals(updated,memory.report(OWNER,Topic.EXPEDITION));
        assertEquals(relay,memory.report(OWNER,Topic.BABEL));
        var saved=memory.writeNbt(new NbtCompound(),null);
        saved.getCompound("reports").getCompound(OWNER.toString()).getCompound("EXPEDITION").remove("target");
        var next=FactionMemory.fromNbt(saved,null);
        assertNull(next.report(OWNER,Topic.EXPEDITION));
        assertEquals(relay,next.report(OWNER,Topic.BABEL));
        assertEquals(3,next.getRep(OWNER,EnclaveOrigin.MINERS));
    }

    @Test void contactsRequireLocalKnowledgeOrSpecialisationAndNeverTrackMovingOpponents() {
        var v=new SubspaceSync.View(true,false,false,false,false,false,GATE,1);
        assertNull(EnclaveContact.expedition(v,false,true,false));
        assertEquals("gate",EnclaveContact.expedition(v,false,false,true));
        assertEquals("gate",EnclaveContact.expedition(v,true,false,false));
        var active=new SubspaceSync.View(true,true,true,false,false,false,GATE,3);
        assertNull(EnclaveContact.expedition(active,true,true,true));
        var relay=new BabelSync.View(true,true,true,false,false,false,10,CONTACT,3);
        assertNull(EnclaveContact.babel(relay,true,false,true));
        assertEquals("relay",EnclaveContact.babel(relay,false,true,true));
        var absent=new BabelSync.View(true,true,true,false,false,false,11,CONTACT,6);
        assertEquals("missing",EnclaveContact.babel(absent,false,true,true));
    }

    @Test void depletedOrHostileEnclavesDoNotOfferRoutineService() {
        assertFalse(EnclaveContact.canShare(-1,0));
        assertFalse(EnclaveContact.canShare(0,3));
        assertTrue(EnclaveContact.canShare(3,3));
        assertEquals(0,EnclaveContact.service(0,3,true));
        assertEquals(0,EnclaveContact.service(1,0,false));
        assertTrue(EnclaveContact.service(1,0,true)>0);
        assertTrue(EnclaveContact.service(3,2,true)>EnclaveContact.service(3,2,false));
    }
}
