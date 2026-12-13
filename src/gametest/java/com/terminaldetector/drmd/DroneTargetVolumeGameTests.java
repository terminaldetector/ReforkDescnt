package com.terminaldetector.drmd;

import com.terminaldetector.drmd.ai.*;
import com.terminaldetector.drmd.entity.ModEntities;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.entity.*;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.*;
import net.minecraft.test.*;
import net.minecraft.util.math.*;

/** Real target selectors; no setTarget calls or manual entity ticks. */
@GameTestPrefix("drmd.dronetargetvolumegametests")
public final class DroneTargetVolumeGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="drone-target-up",tickLimit=140)
    public void acquiresTargetTwentyBlocksAbove(TestContext c){acquire(c,20,ModEntities.DRONE);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="drone-target-down",tickLimit=140)
    public void acquiresTargetTwentyBlocksBelow(TestContext c){acquire(c,-20,ModEntities.DRONE);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="scanner-target-up",tickLimit=140)
    public void scannerAcquiresPreyTwentyBlocksAbove(TestContext c){acquire(c,20,ModEntities.SCANNER);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="seeker-target-down",tickLimit=140)
    public void seekerAcquiresPreyTwentyBlocksBelow(TestContext c){acquire(c,-20,ModEntities.OBLIVION_SEEKER);}
    private static void acquire(TestContext c,int dy,EntityType<? extends net.minecraft.entity.mob.HostileEntity> type) {
        var w=c.getWorld();var at=Vec3d.ofCenter(c.getAbsolutePos(new BlockPos(7,36,7)));
        var drone=type.create(w);var cow=EntityType.COW.create(w);
        if(drone instanceof com.terminaldetector.drmd.entity.DroneEntity member)member.applyRole(AiRole.HEAVY);drone.setPosition(at);drone.setPersistent();
        cow.setPosition(at.add(0,dy,0));cow.setNoGravity(true);cow.setAiDisabled(true);cow.setPersistent();
        cow.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE,-1,4,false,false));
        c.assertTrue(w.spawnEntity(cow)&&w.spawnEntity(drone),"registered target and active drone spawned");
        c.runAtTick(100,()->{
            boolean acquired=drone.getTarget()==cow;
            var actual=drone.getTarget();
            drone.discard();cow.discard();
            c.assertTrue(acquired,"natural vertical target: dy="+dy+" actual="+actual);
            c.complete();
        });
    }
}
