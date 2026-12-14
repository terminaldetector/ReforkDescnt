package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlAARotation;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodyJointSystem;
import com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Items;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.List;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class CreateWorkpieceGameTests {
    private static BlockState bearing(Direction facing) {
        return ModWorldBlocks.MECHANICAL_BEARING.getDefaultState().with(MechanicalBearingBlock.FACING,facing);
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="hyrender-workpiece",tickLimit=200)
    public void workpieceMountAndReturn(TestContext c) {
        var world = c.getWorld();
        var p = new BlockPos(8,170,1536216);
        var chunks = new AiFixtureChunks(world,p,1);
        c.runAtEveryTick(() -> {
            c.assertTrue(c.getTick()<190,"waiting for the workpiece column");
            if (!chunks.entityTicking(p)) return;
            var player = c.createMockCreativeServerPlayerInWorld();
            var drive = ModWorldBlocks.ROTARY_DRIVE.getDefaultState()
                    .with(MechanicalBearingBlock.FACING,Direction.EAST).with(Properties.POWER,15);
            var base = BlockBodyEntity.createLocal(world,List.of(
                    new BlockBodyEntity.Cell(BlockPos.ORIGIN,bearing(Direction.EAST)),
                    new BlockBodyEntity.Cell(BlockPos.ORIGIN.west(),drive)),
                    Vec3d.of(p.west()),Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
            var cut = new CellSnapshot(MicroGrid.build((x,y,z)->x!=3),17,834);
            var material = Blocks.OAK_PLANKS.getDefaultState();
            var joints = BodyJointRegistry.get(world);
            BlockBodyEntity rotor = null;
            try {
                player.setStackInHand(Hand.MAIN_HAND,ModWorldBlocks.MECHANISM_WRENCH.getDefaultStack());
                player.setStackInHand(Hand.OFF_HAND,Items.SLIME_BALL.getDefaultStack());
                player.setPosition(Vec3d.ofCenter(p).add(0,-1,-3));
                world.setBlockState(p,bearing(Direction.WEST),2);
                c.assertTrue(CarvedBlock.restoreRigid(world,p.east(),material,cut),"build asymmetric timber cut");
                c.assertTrue(MechanicalBearingSystem.useWorld(player,p)
                        && MechanicalBearingSystem.useWorld(player,p.east()),"two actual world wrench clicks");
                var links = joints.forBody(base.getUuid());
                c.assertTrue(links.size()==1 && links.getFirst().speed()>.5,"mounted on powered bearing before drift");
                var link = links.getFirst();
                rotor = BodySpatialIndex.find(world,link.b().body()).orElseThrow();
                player.setSneaking(true);
                c.assertTrue(!rotor.useLocalBlock(player,BlockPos.ORIGIN),"powered bearing vetoes return");
                c.assertTrue(base.setLocalBlock(BlockPos.ORIGIN.west(),drive.with(Properties.POWER,0)),"switch off");
                MechanicalBearingSystem.refresh(world,link,base,rotor);
                rotor.physics().withAngularVelocity(new Vec3(.8,0,0));
                c.assertTrue(!rotor.useLocalBlock(player,BlockPos.ORIGIN),"coasting around bearing axis vetoes return");
                rotor.physics().withAngularVelocity(new Vec3(0,0,0));
                world.setBlockState(p.east(),Blocks.GLASS.getDefaultState(),2);
                c.assertTrue(!rotor.useLocalBlock(player,BlockPos.ORIGIN)
                        && cut.equals(rotor.localCut(BlockPos.ORIGIN.east())) && joints.find(link.id()).isPresent()
                        && world.getBlockState(p).isAir() && world.getBlockState(p.east()).isOf(Blocks.GLASS),
                        "blocked return preserves stage, joint, obstructing cell and mask");
                world.setBlockState(p.east(),Blocks.AIR.getDefaultState(),2);
                c.assertTrue(rotor.useLocalBlock(player,BlockPos.ORIGIN) && rotor.isRemoved()
                        && joints.find(link.id()).isEmpty() && !base.isRemoved()
                        && world.getBlockEntity(p.east()) instanceof CarvedBlockEntity piece
                        && piece.source().equals(material) && piece.geometry().equals(cut),
                        "exactly one owner after landing and base remains");
                world.setBlockState(p,Blocks.AIR.getDefaultState(),2);
                world.setBlockState(p.east(),Blocks.AIR.getDefaultState(),2);
                player.setSneaking(false);
                var slab = Blocks.OAK_SLAB.getDefaultState();
                world.setBlockState(p,bearing(Direction.WEST),2);
                world.setBlockState(p.east(),slab,2);
                c.assertTrue(MechanicalBearingSystem.useWorld(player,p)
                        && MechanicalBearingSystem.useWorld(player,p.east()),"intact dry fitting is selectable");
                var intactLink = joints.forBody(base.getUuid()).getFirst();
                rotor = BodySpatialIndex.find(world,intactLink.b().body()).orElseThrow();
                player.setSneaking(true);
                c.assertTrue(rotor.useLocalBlock(player,BlockPos.ORIGIN) && rotor.isRemoved()
                        && world.getBlockState(p.east()).equals(slab) && joints.find(intactLink.id()).isEmpty(),
                        "intact slab mounts and returns without becoming a full block");
                world.setBlockState(p,Blocks.AIR.getDefaultState(),2);
                world.setBlockState(p.east(),Blocks.AIR.getDefaultState(),2);
                base.discard();
                var turn = ImmPtlAARotation.EAST_ROT0;
                var inverted = drive.with(Properties.INVERTED,true);
                rotor = BlockBodyEntity.createLocal(world,List.of(
                        new BlockBodyEntity.Cell(BlockPos.ORIGIN,bearing(Direction.WEST)),
                        new BlockBodyEntity.Cell(BlockPos.ORIGIN.up(),inverted),
                        new BlockBodyEntity.Cell(BlockPos.ORIGIN.east(),material,cut)),
                        Vec3d.of(p.south()),turn.quaternion,Vec3d.ZERO,Vec3d.ZERO);
                var turned = new CellSnapshot(MicroGrid.build((x,y,z)->z!=0),cut.revision(),cut.lastOperation());
                c.assertTrue(rotor.useLocalBlock(player,BlockPos.ORIGIN)
                        && world.getBlockState(p).equals(bearing(Direction.SOUTH))
                        && world.getBlockState(p.up()).equals(inverted.with(MechanicalBearingBlock.FACING,Direction.NORTH))
                        && world.getBlockEntity(p.north()) instanceof CarvedBlockEntity piece
                        && piece.source().equals(material) && piece.geometry().equals(turned),
                        "quarter turn rotates cut, offsets and bearing axis together");
                System.out.println("HYRENDER_WORKPIECE_PASS powered=true blocked=true restored=true rotated=true");
                c.complete();
            } finally {
                if (rotor != null && !rotor.isRemoved()) rotor.discard();
                if (!base.isRemoved()) base.discard();
                player.discard();
                for (var at : List.of(p,p.east(),p.north(),p.up())) world.setBlockState(at,Blocks.AIR.getDefaultState(),2);
                chunks.close();
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="hyrender-workpiece-motion",tickLimit=200)
    public void workpieceTurnsWithOpenCut(TestContext c) {
        var world = c.getWorld();
        var p = new BlockPos(8,170,1536296);
        var chunks = new AiFixtureChunks(world,p,1);
        var started = new boolean[1];
        c.runAtEveryTick(() -> {
            if (started[0]) return;
            c.assertTrue(c.getTick()<190,"waiting for the rotating fixture");
            if (!chunks.entityTicking(p)) return;
            started[0] = true;
            var drive = ModWorldBlocks.ROTARY_DRIVE.getDefaultState()
                    .with(MechanicalBearingBlock.FACING,Direction.EAST).with(Properties.POWER,15);
            var base = BlockBodyEntity.createLocal(world,List.of(
                    new BlockBodyEntity.Cell(BlockPos.ORIGIN,bearing(Direction.EAST)),
                    new BlockBodyEntity.Cell(BlockPos.ORIGIN.west(),drive)),
                    Vec3d.of(p.west()),Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
            var cut = new CellSnapshot(MicroGrid.build((x,y,z)->x==0 || x==3 || y==0 || y==3),23,904);
            var rotor = BlockBodyEntity.createLocal(world,List.of(
                    new BlockBodyEntity.Cell(BlockPos.ORIGIN,bearing(Direction.WEST)),
                    new BlockBodyEntity.Cell(BlockPos.ORIGIN.east(),Blocks.BRICKS.getDefaultState(),cut)),
                    Vec3d.of(p),Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
            base.setPhysicsGravity(false);
            rotor.setPhysicsGravity(false);
            c.assertTrue(MechanicalBearingSystem.connect(world,base,BlockPos.ORIGIN,rotor,BlockPos.ORIGIN),
                    "joint accepts cut rotor");
            c.waitAndRun(1,()->{
                try {
                    var view = new BlockBodyWorldAccess(rotor);
                    for (int i=0;i<20;i++) {
                        base.tick();
                        rotor.tick();
                        BodyJointSystem.solve(world);
                        var from = rotor.localToWorld(new Vec3d(1.5,.5,-1));
                        var to = rotor.localToWorld(new Vec3d(1.5,.5,2));
                        var edge = rotor.localToWorld(new Vec3d(1.125,.5,-1));
                        var end = rotor.localToWorld(new Vec3d(1.125,.5,2));
                        c.assertTrue(cut.equals(rotor.localCut(BlockPos.ORIGIN.east()))
                                && rotor.raycast(from,to).isEmpty() && view.raycastBlockBody(from,to).isEmpty()
                                && rotor.raycast(edge,end).isPresent() && view.raycastBlockBody(edge,end).isPresent(),
                                "moving collider and selection keep the hole and rim on step "+i);
                    }
                    c.assertTrue(Math.abs(rotor.rotation().x())>.01 && base.physics().angularVelocity().length()>.01
                            && BodyJointRegistry.get(world).containsBody(rotor.getUuid()),
                            "motor rotates cut material with a live reaction on the base");
                    System.out.println("HYRENDER_WORKPIECE_MOTION_PASS rotation=true opening=true rim=true");
                    c.complete();
                } finally {
                    base.discard();
                    rotor.discard();
                    chunks.close();
                }
            });
        });
    }
}
