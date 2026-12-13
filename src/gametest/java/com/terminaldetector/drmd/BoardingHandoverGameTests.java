package com.terminaldetector.drmd;

import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class BoardingHandoverGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="boarding-flight-handover")
    public void droneSlotsAreResentOnlyWhenChanged(TestContext c) {
        com.terminaldetector.drmd.network.DroneLoadoutChecks.check(c);
        System.out.println("FLIGHT_LOADOUT_PASS counts=true components=true clear=true");
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="boarding-flight-handover")
    public void movingDeckSuitHandoverKeepsMomentumAndClosesBothInputQueues(TestContext c) {
        BoardingVelocityGameTests.movingDeckSuitHandover(c);
        System.out.println("BOARDING_HANDOVER_PASS momentum=true heading=true stalePositionRejected=true");
        c.complete();
    }
}
