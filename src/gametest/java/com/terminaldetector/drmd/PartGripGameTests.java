package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.entity.RagdollEntity;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.FragmentCarry;
import net.minecraft.block.Blocks;
import com.terminaldetector.drmd.world.contraption.PartGrip;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class PartGripGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="articulated-grip",tickLimit=220)
    public void holdShapesLegAndTripodShinWithoutRetargetOrDuplicate(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(608600,137,65000));
        var chunks=new AiFixtureChunks(world,at,2);
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(!chunks.entityTicking(at,at.add(-16,0,-16),at.add(16,0,16)))return;
            var profile=PhysicsProfileState.get(world);
            var old=profile.profile();
            try{
                profile.set(PhysicsProfile.EXPANDED);
                exercise(c,at,false);
                exercise(c,at.add(10,0,0),true);
                floatingPanel(c,at.add(-10,0,0));
                System.out.println("HYRENDER_PART_GRIP_PASS shapes=6 tripod=7 exclusive=true rotation=true reload=true");
            }finally{
                profile.set(old);
                chunks.close();
            }
            c.complete();
        });
    }

    private static boolean input(ServerPlayerEntity player,int action) {
        return PartGrip.receive(player,new PartGrip.Input(player.getWorld().getRegistryKey().getValue(),
                DescentPlayerData.get(player).portalEpoch(),action));
    }

    private static void floatingPanel(TestContext c,BlockPos at) {
        var world=c.getWorld();
        var cells=new java.util.ArrayList<BlockBodyEntity.Cell>();
        for(int y=0;y<4;y++)for(int x=0;x<4;x++)
            cells.add(new BlockBodyEntity.Cell(new BlockPos(x,y,0),Blocks.BRICKS.getDefaultState()));
        var body=BlockBodyEntity.createLocal(world,cells,Vec3d.of(at));
        var player=c.createMockCreativeServerPlayerInWorld();
        var pig=EntityType.PIG.create(world);
        try {
            body.tick();
            body.setPhysicsGravity(true);
            DescentPlayerData.get(player).setEnabled(false);
            player.setYaw(0);
            player.setPitch(0);
            player.setPosition(body.localToWorld(new Vec3d(1.55,1.5,-4.3)).add(0,-player.getStandingEyeHeight(),0));
            player.setStackInHand(Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
            var hand=new BodyBlockInteraction.Edit(body.getUuid(),body.shapeRevision(),new BlockPos(1,1,0),
                    BodyBlockInteraction.CARRY);
            c.assertTrue(!FragmentCarry.candidate(body) && !BodyBlockInteraction.receive(player,hand),
                    "the empty hand cannot lift sixteen bricks even with gravity on");
            body.setPhysicsGravity(false);
            player.setStackInHand(Hand.MAIN_HAND,ModWorldBlocks.PHYSICS_GRIP.getDefaultStack());
            pig.setPosition(body.localToWorld(new Vec3d(2,4,.5)));
            c.assertTrue(world.spawnEntity(pig) && !input(player,PartGrip.START),"occupied deck refuses a grip");
            pig.discard();
            c.assertTrue(input(player,PartGrip.START) && PartGrip.held(body.getUuid()),"capture free 4x4 panel in zero gravity");
            c.assertTrue(input(player,BodyBlockInteraction.YAW_RIGHT),"queue a local turn on the floating panel");
            var pose=body.rotation();
            BodyBlockInteraction.tick(player);
            var physics=body.physics();
            var state=physics.snapshot();
            c.assertTrue(physics.linearVelocity().lengthSquared()>1e-7 && physics.angularMomentum().lengthSquared()>1e-7
                    && body.rotation().equals(pose),"bounded impulse and turn leave pose integration to D6");
            c.assertTrue(input(player,PartGrip.RELEASE) && !FragmentCarry.held(body.getUuid()) && physics.matches(state)
                    && !body.physicsGravity() && body.cells().size()==16,"release preserves material, momentum and gravity mode");
            System.out.println("HYRENDER_PANEL_GRIP_PASS cells=16 emptyHand=false occupied=false freeFlight=true release=true");
        } finally {
            input(player,PartGrip.RELEASE);
            pig.discard();
            player.discard();
            body.discard();
        }
    }

    private static void exercise(TestContext c,BlockPos at,boolean tripod){
        var world=c.getWorld();
        var area=new Box(at).expand(6,12,6);
        LivingEntity actor=tripod?ModEntities.TRIPOD.create(world):ModEntities.SHAPES_INFANTRY.create(world);
        if(actor instanceof TripodEntity walker)walker.setTripodClass(TripodClass.LIGHT);
        actor.setPosition(Vec3d.ofBottomCenter(at));
        actor.bodyYaw=0;
        actor.setHeadYaw(0);
        actor.setPitch(0);
        actor.setVelocity(new Vec3d(.02,0,0));
        c.assertTrue(world.spawnEntity(actor),"spawn original actor");
        actor.setHealth(0);
        actor.onDeath(world.getDamageSources().fall());
        int drops=world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).size();
        actor.onDeath(world.getDamageSources().fall());
        actor.discard();
        var wrecks=world.getEntitiesByClass(RagdollEntity.class,area,Entity::isAlive);
        c.assertTrue(wrecks.size()==1 && world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).size()==drops,
                "one physical replacement and one loot pass");
        var wreck=wrecks.getFirst();
        int index=tripod?2:4;
        var selected=wreck.simulation().parts().get(index).body();
        c.assertTrue((tripod?wreck.tripodHull():wreck.shapesHull()) && wreck.simulation().parts().size()==(tripod?7:6)
                && Math.abs(wreck.physicsVelocity().x-.4)<1e-6,"retain the original velocity and rig");
        for(int j=0;j<wreck.rig().joints().size();j++)
            c.assertTrue(wreck.simulation().jointError(j)<1e-6,"spawned pose retains each joint");
        var position=selected.position();
        var eye=BoardingSystem.mc(position).add(0,0,-5.5);
        var player=c.createMockCreativeServerPlayerInWorld();
        var rival=c.createMockCreativeServerPlayerInWorld();
        try {
            for(var pilot:java.util.List.of(player,rival)){
                pilot.setPosition(eye.add(0,-pilot.getStandingEyeHeight(),0));
                pilot.setYaw(180);
                pilot.setPitch(0);
                pilot.setStackInHand(Hand.MAIN_HAND,ModWorldBlocks.PHYSICS_GRIP.getDefaultStack());
                var data=DescentPlayerData.get(pilot);
                data.setEnabled(true);
                data.setShipAttitude(0,0,1,1,0,0);
            }
            c.assertTrue(input(player,PartGrip.START) && PartGrip.selectedPart(player.getUuid())==index,
                    "banked personal flight selects exact limb "+index);
            c.assertTrue(!input(rival,PartGrip.START),"two players cannot own the same wreck");
            int turn=tripod?BodyBlockInteraction.PITCH_DOWN:BodyBlockInteraction.ROLL_LEFT;
            c.assertTrue(input(player,turn) && !input(player,turn),"turn has a server cooldown");
            var rotation=selected.rotation();
            BodyBlockInteraction.tick(player);
            c.assertTrue(PartGrip.held(wreck.getUuid()) && selected.position().equals(position)
                    && selected.rotation().equals(rotation) && selected.angularMomentum().lengthSquared()>1e-9,
                    "apply the turn to the limb without teleporting the wreck");
            var snapshot=selected.snapshot();
            c.assertTrue(input(player,PartGrip.RELEASE) && !PartGrip.held(wreck.getUuid())
                    && selected.matches(snapshot),"release preserves linear and angular motion");
            wreck.tick();
            c.assertTrue(Math.abs(ImmPtlQuaternions.dot(rotation,selected.rotation()))<1-1e-8
                    && selected.position().minus(position).lengthSquared()>1e-7,
                    "the normal joint solver advances the selected part");
            var nbt=new NbtCompound();
            c.assertTrue(wreck.saveSelfNbt(nbt),"save articulated pose");
            wreck.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var loaded=EntityType.loadEntityWithPassengers(nbt,world,e->e);
            c.assertTrue(loaded instanceof RagdollEntity && world.spawnEntity(loaded),"restore articulated pose");
            var restored=(RagdollEntity)loaded;
            c.assertTrue(restored.rigVersion()==wreck.rigVersion() && restored.getUuid().equals(wreck.getUuid())
                    && restored.simulation().parts().get(index).body().position().minus(selected.position()).lengthSquared()<1e-12
                    && world.getEntitiesByClass(RagdollEntity.class,area,Entity::isAlive).size()==1,
                    "one persistent owner and the actual saved limb position");
            restored.discard();
        }finally{
            input(player,PartGrip.RELEASE);
            input(rival,PartGrip.RELEASE);
            player.discard();rival.discard();
            if(!wreck.isRemoved())wreck.discard();
            world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).forEach(Entity::discard);
        }
    }
}
