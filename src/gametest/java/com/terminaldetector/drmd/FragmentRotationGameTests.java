package com.terminaldetector.drmd;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.List;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class FragmentRotationGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="empty-hand-roll",tickLimit=180)
    public void onlyAnActiveGripCanTurnTheOriginalFragmentAndReleaseKeepsMomentum(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(608000,140,65000));
        var chunks=new AiFixtureChunks(world,at,1);
        c.runAtEveryTick(()->{
            if(!chunks.entityTicking(at))return;
            var profile=PhysicsProfileState.get(world);
            var prior=profile.profile();
            var actor=c.createMockCreativeServerPlayerInWorld();
            var block=new BlockBodyEntity.Cell(BlockPos.ORIGIN,Blocks.IRON_BLOCK.getDefaultState());
            var body=BlockBodyEntity.createLocal(world,List.of(block),Vec3d.of(at));
            var revision=body.shapeRevision();
            var grab=new BodyBlockInteraction.Edit(body.getUuid(),revision,BlockPos.ORIGIN,BodyBlockInteraction.CARRY);
            var turn=new BodyBlockInteraction.Edit(body.getUuid(),revision,BlockPos.ORIGIN,BodyBlockInteraction.ROLL_LEFT);
            var drop=new BodyBlockInteraction.Edit(body.getUuid(),revision,BlockPos.ORIGIN,BodyBlockInteraction.RELEASE);
            try {
                profile.set(PhysicsProfile.EXPANDED);
                actor.changeGameMode(GameMode.SURVIVAL);
                DescentPlayerData.get(actor).setEnabled(false);
                actor.setStackInHand(Hand.MAIN_HAND,ItemStack.EMPTY);
                body.tick();
                body.setPhysicsGravity(true);
                var centre=body.physicsCentre();
                actor.setPosition(centre.add(.2,-actor.getStandingEyeHeight(),-2.5));
                actor.setYaw(0);actor.setPitch(0);
                c.assertTrue(!BodyBlockInteraction.receive(actor,turn),"a turn never starts a grip");
                c.assertTrue(BodyBlockInteraction.receive(actor,grab),"real off-centre ray acquires the fragment");
                var stale=new BodyBlockInteraction.Edit(body.getUuid(),revision+1,BlockPos.ORIGIN,turn.action());
                c.assertTrue(!BodyBlockInteraction.receive(actor,stale),"reject a stale spin request");
                c.assertTrue(BodyBlockInteraction.receive(actor,turn),"turn around the grip's own axis");
                c.assertTrue(!BodyBlockInteraction.receive(actor,turn),"turn rate is bounded on the server");
                var pose=body.rotation();
                BodyBlockInteraction.tick(actor);
                var speed=body.physicsVelocity();
                var spin=body.physics().angularMomentum();
                c.assertTrue(body.physicsCentre().equals(centre)&&body.rotation().equals(pose)
                    &&spin.z()<0&&speed.z>0,"impulses, no pose assignment");
                c.assertTrue(BodyBlockInteraction.receive(actor,drop),"release");
                c.assertTrue(body.physicsVelocity().equals(speed)&&body.physics().angularMomentum().equals(spin),
                    "release retains world momentum exactly");
                body.tick();
                c.assertTrue(body.rotation().z()<0&&body.physicsCentre().z>centre.z&&body.physicsGravity()
                    &&body.cells().size()==1&&actor.getMainHandStack().isEmpty(),"D6 integrates the original owner");
            } finally {
                BodyBlockInteraction.receive(actor,drop);
                actor.discard();body.discard();chunks.close();profile.set(prior);
            }
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="empty-hand-stone",tickLimit=180)
    public void crouchReleaseLandsOnePartialStoneOnlyOnRealSupport(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608008,140,65000));
        var chunks = new AiFixtureChunks(world, at, 1);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(at)) return;
            var profile = PhysicsProfileState.get(world);
            var prior = profile.profile();
            var actor = c.createMockCreativeServerPlayerInWorld();
            var cut = new CellSnapshot(MicroGrid.build((x,y,z) -> y < 2), 17, 52);
            var cell = new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.STONE.getDefaultState(), cut);
            var body = BlockBodyEntity.createLocal(world, List.of(cell), Vec3d.of(at));
            var grab = new BodyBlockInteraction.Edit(body.getUuid(), body.shapeRevision(), BlockPos.ORIGIN, BodyBlockInteraction.CARRY);
            var land = new BodyBlockInteraction.Edit(body.getUuid(), body.shapeRevision(), BlockPos.ORIGIN, BodyBlockInteraction.SET_DOWN);
            try {
                profile.set(PhysicsProfile.EXPANDED);
                actor.changeGameMode(GameMode.SURVIVAL);
                DescentPlayerData.get(actor).setEnabled(false);
                actor.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
                actor.setSneaking(true);
                body.tick();
                body.setPhysicsGravity(true);
                actor.setPosition(body.physicsCentre().add(0, actor.getY()-actor.getEyeY(), -2.5));
                actor.setYaw(0);
                actor.setPitch(0);
                c.assertTrue(BodyBlockInteraction.receive(actor, grab), "grip real partial stone");
                c.assertTrue(!BodyBlockInteraction.receive(actor, land) && body.isAlive() && world.getBlockState(at).isAir(),
                        "unsupported landing releases the hand and preserves the body");
                world.setBlockState(at.down(), Blocks.BEDROCK.getDefaultState());
                c.assertTrue(BodyBlockInteraction.receive(actor, grab), "grip again after release");
                c.assertTrue(BodyBlockInteraction.receive(actor, land), "land on the underlying bedrock");
                c.assertTrue(body.isRemoved() && world.getBlockEntity(at) instanceof CarvedBlockEntity stone
                        && stone.authoredRigid() && stone.geometry().equals(cut) && actor.getMainHandStack().isEmpty(),
                        "exactly one world owner retains the partial mask, revision and receipt");
            } finally {
                BodyBlockInteraction.receive(actor, new BodyBlockInteraction.Edit(body.getUuid(), body.shapeRevision(),
                        BlockPos.ORIGIN, BodyBlockInteraction.RELEASE));
                actor.discard();
                body.discard();
                world.setBlockState(at, Blocks.AIR.getDefaultState());
                world.setBlockState(at.down(), Blocks.AIR.getDefaultState());
                chunks.close();
                profile.set(prior);
            }
            c.complete();
        });
    }
}
