package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.SupporterEntity;
import com.terminaldetector.drmd.entity.SupporterService;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class DoorGuideGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "supporter-door", tickLimit = 310)
    public void guideOpensOnlyExitAndFliesThroughTheRealDoorway(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(609000,164,65000));
        var door=at.south(3);
        var exit=at.south(5);
        var chunks=new AiFixtureChunks(world,at,1);
        c.runAtEveryTick(new Runnable() {
            ServerPlayerEntity owner;
            SupporterEntity guide;
            int waiting, elapsed, opened;
            boolean crossed;
            Vec3d previous;

            @Override public void run() {
                try {
                    world.resetIdleTimeout();
                    if (owner==null) {
                        if (!chunks.entityTicking(at,exit)) {
                            c.assertTrue(++waiting<90,"no ticking cells around guide corridor");
                            return;
                        }
                        setup();
                        return;
                    }
                    elapsed++;
                    c.assertTrue(guide.isAlive() && owner.isAlive(), "both actors remain in the corridor");
                    c.assertTrue(guide.getPos().squaredDistanceTo(previous)<1, "guide must move continuously");
                    previous=guide.getPos();
                    var lower=world.getBlockState(door);
                    var upper=world.getBlockState(door.up());
                    c.assertTrue(lower.isOf(Blocks.OAK_DOOR) && upper.isOf(Blocks.OAK_DOOR)
                            && lower.get(Properties.DOUBLE_BLOCK_HALF)==DoubleBlockHalf.LOWER
                            && upper.get(Properties.DOUBLE_BLOCK_HALF)==DoubleBlockHalf.UPPER
                            && lower.get(Properties.OPEN).equals(upper.get(Properties.OPEN)),
                            "both halves must remain intact with equal OPEN state");
                    if (lower.get(Properties.OPEN) && opened==0) opened=elapsed;
                    if (guide.getBlockPos().getZ()==door.getZ()) {
                        c.assertTrue(opened!=0 && lower.get(Properties.OPEN)
                                && !world.getBlockCollisions(guide,guide.getBoundingBox().contract(1e-6)).iterator().hasNext(),
                                "guide flies through the opening without clipping the open leaf");
                        crossed=true;
                    }
                    if (guide.guiding()) {
                        c.assertTrue(elapsed<195,"stalled guide at "+guide.getPos().subtract(Vec3d.of(at))+" opened="+opened);
                        return;
                    }
                    c.assertTrue(opened!=0 && crossed && guide.holding() && guide.getBlockPos().equals(exit)
                            && world.isSkyVisible(exit), "guide must reach sole skylight via intact door. opened="+opened
                            +" crossed="+crossed+" relative="+guide.getPos().subtract(Vec3d.of(at)));
                    c.assertTrue(owner.getMainHandStack().isEmpty() && owner.getBlockPos().equals(at),
                            "owner remained at the entrance with empty hand");
                    c.assertTrue(SupporterService.action(owner,5),"dismiss guide after crossing");
                    System.out.println("SUPPORTER_DOOR_PASS opened="+opened+" crossed=true exitTicks="+elapsed);
                    close();
                    c.complete();
                } catch (Throwable failure) {
                    close();
                    throw failure;
                }
            }

            private void setup() {
                // A sealed, one-wide, two-high tunnel. Only the far end sees the sky.
                // With a real open leaf the free width is 13/16, just over the 12/16 drone.
                for (int z=-2;z<=6;z++) for (int x=-1;x<=1;x++) {
                    var p=at.add(x,0,z);
                    world.setBlockState(p.down(2),Blocks.BEDROCK.getDefaultState(),2);
                    world.setBlockState(p.down(),Blocks.IRON_BLOCK.getDefaultState(),2);
                    if (!p.equals(exit)) world.setBlockState(p.up(2),Blocks.IRON_BLOCK.getDefaultState(),2);
                    if (x==0 && z!=-2 && z!=6) continue;
                    world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),2);
                    world.setBlockState(p.up(),Blocks.IRON_BLOCK.getDefaultState(),2);
                }
                var leaf=Blocks.OAK_DOOR.getDefaultState().with(Properties.HORIZONTAL_FACING,Direction.SOUTH)
                        .with(Properties.OPEN,false).with(Properties.POWERED,false);
                world.setBlockState(door,leaf.with(Properties.DOUBLE_BLOCK_HALF,DoubleBlockHalf.LOWER),2);
                world.setBlockState(door.up(),leaf.with(Properties.DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER),2);
                c.assertTrue(world.getBlockState(door).isOf(Blocks.OAK_DOOR)
                        && !world.getBlockState(door).get(Properties.OPEN) && world.isSkyVisible(exit),
                        "closed oak doorway and daylight beyond");
                owner=c.createMockCreativeServerPlayerInWorld();
                owner.changeGameMode(GameMode.SURVIVAL);
                owner.getInventory().clear();
                owner.setPosition(Vec3d.of(at).add(.5,0,.2));
                owner.setNoGravity(true);
                owner.setVelocity(Vec3d.ZERO);
                owner.setYaw(0);
                owner.setPitch(0);
                DescentPlayerData.get(owner).setEnabled(false);
                c.assertTrue(owner.getMainHandStack().isEmpty() && SupporterService.action(owner,0),
                        "summon with empty hand, 2.8 blocks from the closed panel");
                var bots=world.getEntitiesByClass(SupporterEntity.class,new Box(at).expand(9),Entity::isAlive);
                c.assertTrue(bots.size()==1,"one guide");
                guide=bots.getFirst();
                previous=guide.getPos();
                c.assertTrue(previous.z<door.getZ() && Math.abs(previous.z-owner.getZ()-1.65)<.01,
                        "guide spawned between the owner and the door");
                c.assertTrue(SupporterService.action(owner,2) && guide.guiding(),"start normal exit search");
            }

            private void close() {
                if (guide!=null) guide.discard();
                if (owner!=null) owner.discard();
                chunks.close();
            }
        });
    }
}
