package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import net.minecraft.util.Hand;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;
import java.util.ArrayList;
import java.util.UUID;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class CitadelMountGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="citadel-interface",tickLimit=180)
    public void districtPowerSurvivesUnloadAndSupportsRepair(TestContext c) {
        var world=c.getWorld();
        var pos=Vec3d.ofCenter(c.getAbsolutePos(new BlockPos(0,164,0)));
        var hub=BlockBodyEntity.createLocal(world,OrbitalStationPage.cells(7),pos);
        var base=new AsteroidOrbitRecord.Pose(pos.subtract(Vec3d.of(OrbitalStationPage.offset(7))),
            Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
        var mount=CitadelMount.POWER;
        var pose=mount.pose(base);
        var power=BlockBodyEntity.createLocal(world,CitadelWing.cells(0),pose.centre(),pose.rotation(),Vec3d.ZERO,Vec3d.ZERO);
        try{
            c.assertTrue(mount.aligned(hub,power)&&mount.base(power).centre().distanceTo(base.centre())<1e-6,"mount transform");
            var ids=new ArrayList<UUID>();
            for(int i=0;i<18;i++)ids.add(UUID.randomUUID());
            ids.set(7,hub.getUuid());ids.set(14,power.getUuid());
            var state=new OrbitalStationState();state.started=true;
            state.updateDistricts(world,ids,id->false);
            c.assertTrue(state.gridOnline()&&power.passengerGravity().y()<0,"wing supplies power");
            var at=CitadelWing.switchPos(0);
            var lever=power.getLocalBlock(at);
            c.assertTrue(power.setLocalBlock(at,lever.with(Properties.POWERED,false)),"switch");
            state.updateDistricts(world,ids,id->false);
            var tag=new NbtCompound();state.write(tag);
            var restored=new OrbitalStationState();restored.read(tag);
            c.assertTrue(!restored.gridOnline()&&power.passengerGravity().y()==0,"saved isolation");
            c.assertTrue(power.setLocalBlock(at,lever),"repair");
            restored.updateDistricts(world,ids,id->false);
            c.assertTrue(restored.gridOnline(),"repair restores supply");
            var left=new BlockPos(18,0,-3);
            var right=new BlockPos(25,0,3);
            var supply=power.getLocalBlock(left);
            var air=net.minecraft.block.Blocks.AIR.getDefaultState();
            c.assertTrue(power.setLocalBlock(left,air) && CitadelWing.fed(power,0),
                    "one cut leaves the other cable live");
            c.assertTrue(power.setLocalBlock(right,air),"second cable can be removed");
            restored.updateDistricts(world,ids,id->false);
            var lamp=new BlockPos(90,1,-6);
            c.assertTrue(!restored.gridOnline() && !power.getLocalBlock(lamp).get(Properties.LIT),
                    "both damaged supplies darken the dock with the lever still on");
            c.assertTrue(power.setLocalBlock(left,supply),"replace one conductor");
            restored.updateDistricts(world,ids,id->false);
            c.assertTrue(restored.gridOnline() && power.getLocalBlock(lamp).get(Properties.LIT),
                    "the power indicator follows a material repair");
            var first=new BlockPos(57,22,-10);
            var second=new BlockPos(70,22,10);
            var cap=power.getLocalBlock(first);
            c.assertTrue(restored.circuits(0)==3 && power.setLocalBlock(first,air),"remove cooling head");
            restored.updateDistricts(world,ids,id->false);
            c.assertTrue(restored.circuits(0)==2 && restored.gridOnline()
                            && !power.getLocalBlock(new BlockPos(75,2,-2)).get(Properties.LIT)
                            && power.getLocalBlock(new BlockPos(75,2,2)).get(Properties.LIT),
                    "individual console lamps follow their own cooling circuit");
            c.assertTrue(power.setLocalBlock(second,air),"remove redundant bank");
            restored.updateDistricts(world,ids,id->false);
            var saved=new NbtCompound();restored.write(saved);
            var cold=new OrbitalStationState();cold.read(saved);
            c.assertTrue(!cold.gridOnline() && cold.powerLoss()==0 && power.passengerGravity().y()<0,
                    "automation remains down while unloaded; the deck keeps its house power");
            c.assertTrue(power.setLocalBlock(first,cap),"replace a cooling head in flight");
            cold.updateDistricts(world,ids,id->false);
            c.assertTrue(cold.gridOnline() && cold.circuits(0)==1,"repair recovers one circuit");
            cold.updateDistricts(world,ids,id->id.equals(ids.get(3)));
            c.assertTrue(!cold.gridOnline() && cold.powerLoss()==15,"destroyed middle spine cuts the downstream bus");
            System.out.println("CITADEL_BUS_PASS cells="+power.cells().size());
        } finally {power.discard();hub.discard();}
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="citadel-service-bed",tickLimit=180)
    public void aCapturedFactoryRechargesOnlyOverAnIntactPoweredBed(TestContext c) {
        var world=c.getWorld();var player=c.createMockCreativeServerPlayerInWorld();
        var origin=Vec3d.ofCenter(c.getAbsolutePos(new BlockPos(1,130,1)));
        var turn=new Quat(0,Math.sin(.45),0,Math.cos(.45));
        var body=BlockBodyEntity.createLocal(world,CitadelWing.cells(1),origin,turn,Vec3d.ZERO,Vec3d.ZERO);
        try {
            var state=new OrbitalStationState();state.started=true;
            var data=DescentPlayerData.get(player);data.setEnabled(true);
            data.setEnergyMax(100);data.setShieldMax(100);data.setEnergy(85);data.setShield(95);
            player.setPosition(body.localToWorld(new Vec3d(54.5,5.01,-10.5)));
            c.assertTrue(!state.serviceDock(player,body),"unclaimed production cannot supply a boarder");
            state.access(player,body,1,()->{});
            var tag=new NbtCompound();state.write(tag);
            var restored=new OrbitalStationState();restored.read(tag);
            c.assertTrue(restored.serviceDock(player,body)&&data.getEnergy()==95&&data.getShield()==100,
                "the saved owner recharges on the turned line without overcharging");
            var air=net.minecraft.block.Blocks.AIR.getDefaultState();
            c.assertTrue(body.setLocalBlock(new BlockPos(54,7,-9),air),"disconnect the first crane");
            restored.rememberPanel(1,body);
            c.assertTrue(!restored.serviceDock(player,body)&&data.getEnergy()==95,"only its own live line can feed a bed");
            player.setPosition(body.localToWorld(new Vec3d(64.5,5.01,11.5)));
            c.assertTrue(restored.serviceDock(player,body)&&data.getEnergy()==100,"other line remains available");
            data.setEnergy(50);
            c.assertTrue(body.setLocalBlock(new BlockPos(64,4,11),air)&&!restored.serviceDock(player,body),
                "missing glass pad prevents charging in empty space");
        } finally {player.discard();body.discard();}
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="citadel-command",tickLimit=180)
    public void commandLocksFollowIndividualMastsAndClearOnRelease(TestContext c) {
        var world=c.getWorld();
        var origin=Vec3d.of(c.getAbsolutePos(new BlockPos(0,90,0))).subtract(73,-7,0);
        var captain=c.createMockCreativeServerPlayerInWorld();
        var visitor=c.createMockCreativeServerPlayerInWorld();
        var command=BlockBodyEntity.createLocal(world,CitadelWing.cells(3),origin);
        try {
            captain.setPosition(origin.add(67,-7,7));
            visitor.setPosition(origin.add(67,-7,-7));
            var state=new OrbitalStationState();state.started=true;
            state.access(captain,command,3,()->{});
            captain.setStackInHand(Hand.OFF_HAND,net.minecraft.item.Items.REDSTONE.getDefaultStack());
            state.access(captain,command,3,()->{});
            var tag=new NbtCompound();state.write(tag);
            var restored=new OrbitalStationState();restored.read(tag);
            var left=new BlockPos(69,-6,-6);
            var right=new BlockPos(71,-6,6);
            var leftDoor=new BlockPos(70,-7,-7);
            var rightDoor=new BlockPos(70,-7,7);
            restored.usePassage(visitor,command,3,left);
            c.assertTrue(!command.getLocalBlock(leftDoor).get(Properties.OPEN),"command lock survives reload");
            restored.usePassage(captain,command,3,right);
            c.assertTrue(command.getLocalBlock(rightDoor).get(Properties.OPEN),"captain retains access");
            c.assertTrue(command.setLocalBlock(new BlockPos(64,24,-11),net.minecraft.block.Blocks.AIR.getDefaultState()),
                    "remove one antenna");
            restored.usePassage(visitor,command,3,left);
            restored.usePassage(visitor,command,3,right);
            c.assertTrue(command.getLocalBlock(leftDoor).get(Properties.OPEN)
                    && command.getLocalBlock(rightDoor).get(Properties.OPEN),"only the damaged side yields local control");
            captain.setSneaking(true);
            restored.access(captain,command,3,()->{});
            restored.access(visitor,command,3,()->{});
            restored.usePassage(captain,command,3,right);
            c.assertTrue(!command.getLocalBlock(rightDoor).get(Properties.OPEN),"next captain does not inherit restrictions");
        } finally {command.discard();visitor.discard();captain.discard();}
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="citadel-passage",tickLimit=180)
    public void archiveBypassAndWallSwitchFollowPhysicalHatches(TestContext c) {
        var world=c.getWorld();
        var origin=Vec3d.of(c.getAbsolutePos(new BlockPos(0,60,0))).subtract(73,-7,-7);
        var player=c.createMockCreativeServerPlayerInWorld();
        var archive=BlockBodyEntity.createLocal(world,CitadelWing.cells(2),origin);
        try {
            player.setPosition(origin.add(67,-7,-7));
            var door=new BlockPos(70,-7,-7);
            var control=new BlockPos(69,-6,-6);
            var hatch=new BlockPos(77,0,-7);
            c.assertTrue(CitadelWing.openBypass(player,archive,1),"one live reader bank opens its own lane");
            c.assertTrue(archive.getLocalBlock(door).get(Properties.OPEN)
                    && archive.getLocalBlock(door.up()).get(Properties.OPEN)
                    && archive.getLocalBlock(control).get(Properties.POWERED)
                    && archive.getLocalBlock(hatch).get(Properties.OPEN)
                    && !archive.getLocalBlock(hatch.add(0,0,14)).get(Properties.OPEN),"working side only");
            c.assertTrue(CitadelWing.togglePassage(player,archive,2,control),"bulkhead lever closes the route");
            c.assertTrue(!archive.getLocalBlock(door).get(Properties.OPEN)
                    && !archive.getLocalBlock(control.east(2)).get(Properties.POWERED)
                    && !archive.getLocalBlock(hatch).get(Properties.OPEN),"both wall switches follow closure");
            player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            var data=DescentPlayerData.get(player);
            data.setEnabled(true);
            data.setShipAttitude(1,0,0,0,0,1);
            player.setYaw(90);
            player.setPitch(0);
            player.setStackInHand(Hand.MAIN_HAND,ModWorldBlocks.MECHANISM_WRENCH.getDefaultStack());
            var eye=archive.localToWorld(Vec3d.ofCenter(door.up())).add(-3,0,0);
            player.setPosition(eye.add(0,player.getY()-player.getEyeY(),0));
            var use=new BodyBlockInteraction.Edit(archive.getUuid(),archive.shapeRevision(),door.up(),BodyBlockInteraction.USE);
            c.assertTrue(BodyBlockInteraction.receive(player,use) && archive.getLocalBlock(door).get(Properties.OPEN),
                    "rolled pilot opens the moving door while vanilla aim points away");
        } finally {archive.discard();player.discard();}
        c.complete();
    }
}
