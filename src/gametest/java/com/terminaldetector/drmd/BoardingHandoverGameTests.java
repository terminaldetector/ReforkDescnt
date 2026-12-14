package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.network.BoardingNetworking;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.contraption.boarding.DynamicBodyAttachment;
import net.minecraft.block.Blocks;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import java.util.List;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class BoardingHandoverGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="boarding-flight-handover")
    public void passengerPacketSeparatesGravityBearingAndNextMovingDeck(TestContext c) {
        var w=c.getWorld();var at=c.getAbsolutePos(new BlockPos(4,130,4));
        var cells=List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN,Blocks.IRON_BLOCK.getDefaultState()));
        var a=BlockBodyEntity.createLocal(w,cells,Vec3d.of(at));
        var b=BlockBodyEntity.createLocal(w,cells,Vec3d.of(at.east()),Quat.IDENTITY,new Vec3d(0,0,2),new Vec3d(0,.4,0));
        var next=BlockBodyEntity.createLocal(w,cells,Vec3d.of(at.east(2)),Quat.IDENTITY,new Vec3d(1,0,0),Vec3d.ZERO);
        try {
            a.setPassengerGravity(new Vec3(0,-9.81,0));
            var actor=new DynamicBodyAttachment.State(BoardingSystem.pure(Vec3d.ofCenter(at.east()).add(0,.5,0)),
                new Vec3(0,0,2),true,b.getId(),Quat.IDENTITY,a.getId());
            var packet=BoardingSystem.snapshot(w,7,11,true,actor);
            var buffer=new RegistryByteBuf(io.netty.buffer.Unpooled.buffer(),w.getRegistryManager());
            try {
                BoardingNetworking.State.CODEC.encode(buffer,packet);
                var data=BoardingNetworking.State.CODEC.decode(buffer);
                c.assertTrue(packet.equals(data)&&buffer.readableBytes()==0,"multi-deck packet round trip");
                c.assertTrue(data.primaryId()==a.getId()&&data.body().fixed().size()==1&&data.decks().size()==2,
                    "gravity, bearing and neighbouring deck retain three independent trajectories");
                var bearing=data.decks().getFirst();
                c.assertTrue(bearing.id()==b.getId()&&bearing.motion().vz()==b.physics().linearVelocity().z()
                    &&bearing.motion().ly()==b.physics().angularMomentum().y()
                    &&bearing.motion().fixed().getFirst().portalEpoch()==b.portalEpoch(),"rotating platform has its own momentum and portal epoch");
                c.assertTrue(data.decks().getLast().id()==next.getId(),"nearest reachable neighbour is forecast");
            } finally {buffer.release();}
            next.discard();
            var reduced=BoardingSystem.snapshot(w,7,12,true,actor);
            c.assertTrue(reduced.decks().size()==1&&reduced.decks().getFirst().id()==b.getId(),"discarded preview never detaches the passenger");
            c.assertTrue(BoardingSystem.snapshot(w,7,13,false,actor).decks().isEmpty(),"lease release clears extra trajectories");
        } finally {a.discard();b.discard();next.discard();}
        c.complete();
    }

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
