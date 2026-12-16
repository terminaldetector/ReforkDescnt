package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.contraption.BodyShapeCodec;
import com.terminaldetector.drmd.world.contraption.mech.MechPilot;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.reactor.ReactorControlBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCycle;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.Direction;
import java.util.LinkedHashMap;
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
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="citadel-reactor",tickLimit=220)
    public void galleryAndMovingReactorLoseAndRecoverPowerTogether(TestContext c) {
        var world=c.getWorld();
        var plot=c.getAbsolutePos(new BlockPos(4,70,4));
        var at=new BlockPos((plot.getX()&~15)+8,plot.getY(),(plot.getZ()&~15)+8);
        var scale=PlanetScale.LIGHT;
        var station=HaloCitadel.auxiliaryCore(scale);
        var blueprint=new ArrayList<BlockBodyEntity.Cell>();
        var cells=new ArrayList<BlockPos>();
        cells.add(BlockPos.ORIGIN);
        for (var dir : Direction.values()) {
            cells.add(BlockPos.ORIGIN.offset(dir));
            if (dir.getAxis()!=Direction.Axis.X) cells.add(BlockPos.ORIGIN.offset(dir,2));
        }
        for (var local : cells) {
            var p=station.add(local);
            var state=EarthHalo.sample(scale,p.getX(),p.getY(),p.getZ());
            blueprint.add(new BlockBodyEntity.Cell(local,state));
        }
        var end=BlockPos.ORIGIN.south(2);
        var lamp=at.east(2);
        var prior=new LinkedHashMap<BlockPos,BlockState>();
        c.runAtEveryTick(new Runnable() {
            BlockBodyEntity body;
            int ticks, wait;
            boolean finished;

            void close() {
                finished=true;
                if (body!=null) body.discard();
                prior.forEach((p,state)->world.setBlockState(p,state));
            }

            void checkPower(int stage, boolean lit) {
                c.assertTrue(world.getBlockState(at).get(ReactorCoreBlock.STAGE)==stage
                        && body.getLocalBlock(BlockPos.ORIGIN).get(ReactorCoreBlock.STAGE)==stage,
                        "both grids reach the expected power state");
                c.assertTrue(world.getBlockState(lamp).get(Properties.LIT)==lit,
                        "the axial power socket drives the gallery lamp");
            }

            @Override public void run() {
                if (finished) return;
                try {
                    world.resetIdleTimeout();
                    if (body==null) {
                        c.assertTrue(++wait<80,"the test column becomes entity-ticking");
                        if (!world.shouldTickEntity(at)) return;
                        for (var cell : blueprint) {
                            var pos=at.add(cell.pos());
                            prior.put(pos,world.getBlockState(pos));
                            world.setBlockState(pos,cell.state());
                        }
                        prior.put(lamp,world.getBlockState(lamp));
                        world.setBlockState(lamp,Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true));
                        body=BlockBodyEntity.createLocal(world,blueprint,Vec3d.of(at.up(12)));
                        body.setPhysicsGravity(false);
                    }
                    switch (++ticks) {
                        case 5 -> {
                            checkPower(ReactorCycle.STATION,true);
                            var empty=Blocks.AIR.getDefaultState();
                            c.assertTrue(world.setBlockState(at.add(end),empty) && body.setLocalBlock(end,empty),
                                    "remove a second-ring emitter on each grid");
                        }
                        case 16 -> {
                            checkPower(ReactorCycle.CRITICAL,false);
                            var saved=BodyShapeCodec.read(BodyShapeCodec.write(body.cells()));
                            c.assertTrue(saved.equals(body.cells()),"the critical clock survives palette encoding");
                            var repair=ModWorldBlocks.REACTOR_EMITTER.getDefaultState();
                            c.assertTrue(world.setBlockState(at.add(end),repair) && body.setLocalBlock(end,repair),
                                    "put both emitters back before the next pulse");
                        }
                        case 120 -> {
                            checkPower(ReactorCycle.STATION,true);
                            close();
                            c.complete();
                        }
                    }
                } catch (RuntimeException | Error failure) {
                    close();
                    throw failure;
                }
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="citadel-reactor-legacy")
    public void legacyControlPaletteAndStationKeepTheirOwnSupply(TestContext c) {
        var grid=new ArrayList<BlockBodyEntity.Cell>();
        var old=OrbitalStationEngineering.POWER_CELL;
        var control=old.down();
        grid.add(new BlockBodyEntity.Cell(control,ModWorldBlocks.SHIP_CONTROL_CORE.getDefaultState()));
        grid.add(new BlockBodyEntity.Cell(old,ModWorldBlocks.UNSTABLE_REACTOR.getDefaultState()));
        grid.add(new BlockBodyEntity.Cell(old.up(),Blocks.LEVER.getDefaultState()
                .with(Properties.BLOCK_FACE,net.minecraft.block.enums.BlockFace.FLOOR).with(Properties.POWERED,true)));
        for (var dir : Direction.Type.HORIZONTAL)
            grid.add(new BlockBodyEntity.Cell(control.offset(dir),ModWorldBlocks.SHIP_THRUSTER.getDefaultState()));
        var saved=BodyShapeCodec.write(grid);
        saved.getList("palette",NbtElement.COMPOUND_TYPE).getCompound(0).remove("Properties");
        var body=BlockBodyEntity.createLocal(c.getWorld(),BodyShapeCodec.read(saved),
                Vec3d.of(c.getAbsolutePos(new BlockPos(4,75,4))));
        try {
            c.assertTrue(!body.getLocalBlock(control).get(ReactorControlBlock.LINKED)
                    && OrbitalStationEngineering.powered(body),"legacy controls and station survive reload");
            var pilot=new MechPilot(UUID.randomUUID(),control,false);
            var zero=new Vec3(0,0,0);
            var drive=body.controlCore();
            drive.attachMech(pilot);
            drive.requestPilot(body,pilot,zero,zero);
            c.assertTrue(drive.layoutStatus().equals("READY"),"old craft require no new module");
            c.assertTrue(body.setLocalBlock(control,body.getLocalBlock(control).with(ReactorControlBlock.LINKED,true)),
                    "a new controller can opt into reactor power");
            drive.requestPilot(body,pilot,zero,zero);
            c.assertTrue(drive.layoutStatus().equals("REACTOR_OFFLINE"),"legacy station material is not a modular supply");
            c.assertTrue(body.setLocalBlock(control.down(),ModWorldBlocks.REACTOR_CORE.getDefaultState()),"fit a compact module");
            drive.requestPilot(body,pilot,zero,zero);
            c.assertTrue(drive.layoutStatus().equals("READY"),"the real module now supplies all four motors");
        } finally { body.discard(); }
        c.complete();
    }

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
            var scoped=new BodyBlockInteraction.FlightEdit(player.getWorld().getRegistryKey().getValue(),data.portalEpoch(),use);
            c.assertTrue(!BodyBlockInteraction.receive(player,use),"walking click cannot act through flight controls");
            c.assertTrue(BodyBlockInteraction.receiveFlight(player,scoped) && archive.getLocalBlock(door).get(Properties.OPEN),
                    "rolled pilot opens the moving door while vanilla aim points away");
        } finally {archive.discard();player.discard();}
        c.complete();
    }
}
