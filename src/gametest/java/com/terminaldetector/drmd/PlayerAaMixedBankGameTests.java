package com.terminaldetector.drmd;

import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.test.*;

/** New controls; not part of the previously sealed82-case gate. */
@GameTestPrefix("drmd.playeraamixedbankgametests")
public final class PlayerAaMixedBankGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="aa-material-future-mixed",tickLimit=300)
    public void futureOwnershipPausesAllMixedBanksWhileOrdinaryNeighborStillFires(TestContext c){PlayerAaMaterialFixture.run(c,PlayerAaMaterialFixture.Kind.FUTURE_MIXED);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="aa-material-corrupt-mixed",tickLimit=300)
    public void corruptOwnershipPausesAllMixedBanksWhileOrdinaryNeighborStillFires(TestContext c){PlayerAaMaterialFixture.run(c,PlayerAaMaterialFixture.Kind.CORRUPT_MIXED);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="aa-material-empty-mixed",tickLimit=300)
    public void validEmptyOwnershipKeepsActualMixedBankLaserAndRocketCadence(TestContext c){PlayerAaMaterialFixture.run(c,PlayerAaMaterialFixture.Kind.EMPTY_MIXED);}
}
