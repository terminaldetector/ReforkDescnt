package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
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
            System.out.println("CITADEL_BUS_PASS cells="+power.cells().size());
        } finally {power.discard();hub.discard();}
        c.complete();
    }
}
