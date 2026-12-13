package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.world.babel.BabelLift;
import com.terminaldetector.drmd.world.babel.BabelSystem;
import net.minecraft.block.Blocks;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class BabelLiftGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "babel-lift", tickLimit = 760)
    public void relayControlsTwoWayPhysicalLift(TestContext c) {
        var world = c.getWorld();
        var relay = new BlockPos(1424001,82,1424001);
        var bottom = relay.south(4);
        var top = bottom.up(128);
        var obstacle = bottom.east(3);
        var chunks = new AiFixtureChunks(world,relay,1);
        c.runAtEveryTick(new Runnable() {
            ServerPlayerEntity player;
            Vec3d previous;
            int elapsed, phase;
            double baseline;
            boolean batched;

            @Override public void run() {
                try {
                    world.resetIdleTimeout();
                    c.assertTrue(++elapsed<748,"lift timed out in phase "+phase);
                    if (player==null) {
                        if (!chunks.entityTicking(relay,top)) return;
                        setup();
                        return;
                    }
                    var pos = player.getPos();
                    c.assertTrue(pos.squaredDistanceTo(previous)<.5,"no position jumps in phase "+phase);
                    c.assertTrue(player.isAlive() && !player.hasNoGravity() && !player.getAbilities().flying
                            && world.isSpaceEmpty(player,player.getBoundingBox().contract(1e-5)),
                            "ordinary colliding survival player throughout the ride");
                    c.assertTrue(player.getAttributeValue(EntityAttributes.GENERIC_GRAVITY)==(BabelLift.active(player)?0:baseline),
                            "client gravity must be suspended only during an active ride in phase "+phase);
                    if (BabelLift.active(player)) {
                        if (phase==5 && pos.y>bottom.getY()+9) {
                            world.setBlockState(top,Blocks.AIR.getDefaultState(),2);
                            phase=6;
                        }
                        if (phase==6) c.assertTrue(pos.y<bottom.getY()+16,
                                "a lost destination must brake and reverse close to the fault");
                        if (phase==1 && pos.y>bottom.getY()+9) {
                            world.setBlockState(relay,Blocks.AIR.getDefaultState(),2);
                            phase=2;
                        }
                        // A mock server player has no client to apply the velocity packet.
                        // Use the ordinary collision resolver, without any position correction.
                        if (phase==3 && !batched && pos.y>bottom.getY()+48) {
                            // Simulate a slow client submitting eight ordinary steps before
                            // the next world tick. Each step must still use collision resolution.
                            for (int i=0;i<7;i++) player.move(MovementType.SELF,player.getVelocity());
                            c.assertTrue(player.getY()-pos.y>4,"fixture must exercise the old four-block cutoff");
                            batched=true;
                        }
                        previous=player.getPos();
                        player.move(MovementType.SELF,player.getVelocity());
                        return;
                    }
                    switch (phase) {
                        case 0 -> {
                            c.assertTrue(pos.x<obstacle.getX() && world.getBlockState(obstacle).isOf(Blocks.IRON_BLOCK),
                                    "an obstruction releases the passenger before impact");
                            world.setBlockState(obstacle,Blocks.AIR.getDefaultState(),2);
                            standBelow();
                            start(bottom);
                            phase=1;
                        }
                        case 2 -> {
                            c.assertTrue(pos.y>bottom.getY()+9 && player.hasStatusEffect(StatusEffects.SLOW_FALLING),
                                    "power loss releases the rider with a fall arrest pulse");
                            restore();
                            standBelow();
                            player.removeStatusEffect(StatusEffects.SLOW_FALLING);
                            start(bottom);
                            phase=3;
                        }
                        case 3 -> {
                            c.assertTrue(batched,"ascent recovered from batched motion");
                            checkArrival(top);
                            player.move(MovementType.SELF,new Vec3d(0,-.55,0));
                            start(top);
                            phase=4;
                        }
                        case 4 -> {
                            checkArrival(bottom);
                            player.move(MovementType.SELF,new Vec3d(0,-.55,0));
                            var floor=top.add(2,-1,0);
                            world.setBlockState(floor,Blocks.AIR.getDefaultState(),2);
                            BabelLift.use(player,bottom);
                            c.assertTrue(!BabelLift.active(player)
                                            && player.getAttributeValue(EntityAttributes.GENERIC_GRAVITY)==baseline,
                                    "a missing receiving deck must prevent departure");
                            world.setBlockState(floor,Blocks.IRON_BLOCK.getDefaultState(),2);
                            start(bottom);
                            phase=5;
                        }
                        case 6 -> {
                            checkArrival(bottom);
                            c.assertTrue(world.isAir(top) && BabelSystem.powered(world,bottom),
                                    "a lost upper console was not respawned and did not cut relay power");
                            System.out.println("BABEL_LIFT_PASS twoWay=128 obstruction=true powerLoss=true brokenDeck=true returnToOrigin=true ticks="+elapsed);
                            close();
                            c.complete();
                        }
                        default -> c.assertTrue(false,"unexpected dismount in phase "+phase+" at "+pos.subtract(Vec3d.of(bottom)));
                    }
                } catch (Throwable failure) {
                    close();
                    throw failure;
                }
            }

            private void setup() {
                for (var pad : new BlockPos[]{bottom,top}) {
                    for (int x=0;x<=2;x++) world.setBlockState(pad.add(x,-1,0),Blocks.IRON_BLOCK.getDefaultState(),2);
                    world.setBlockState(pad,ModBlocks.BABEL_LIFT.getDefaultState(),2);
                }
                world.setBlockState(relay,Blocks.AIR.getDefaultState(),2);
                world.setBlockState(relay,ModBlocks.BABEL_RELAY.getDefaultState(),2);
                c.assertTrue(BabelSystem.bind(world,relay),"bind physical station to the fixture");
                player=c.createMockCreativeServerPlayerInWorld();
                player.changeGameMode(GameMode.SURVIVAL);
                player.getAbilities().flying=false;
                player.setNoGravity(false);
                player.getAttributeInstance(EntityAttributes.GENERIC_GRAVITY).setBaseValue(.065);
                baseline=player.getAttributeValue(EntityAttributes.GENERIC_GRAVITY);
                c.assertTrue(baseline>0,"the passenger has custom gravity");
                player.getInventory().clear();
                DescentPlayerData.get(player).setEnabled(false);
                standBelow();
                BabelLift.use(player,bottom);
                c.assertTrue(!BabelLift.active(player),"offline relay cannot start the lift");
                restore();
                standBelow();
                DescentPlayerData.get(player).setEnabled(true);
                BabelLift.use(player,bottom);
                c.assertTrue(!BabelLift.active(player),"6DoF already owns the movement");
                DescentPlayerData.get(player).setEnabled(false);
                start(bottom);
                BabelLift.use(player,bottom);
                c.assertTrue(!BabelLift.active(player) && player.getAttributeValue(EntityAttributes.GENERIC_GRAVITY)==baseline,
                        "second click cancels and restores gravity");
                world.setBlockState(obstacle,Blocks.IRON_BLOCK.getDefaultState(),2);
                start(bottom);
            }

            private void restore() {
                world.setBlockState(relay,ModBlocks.BABEL_RELAY.getDefaultState(),2);
                player.setPosition(Vec3d.of(relay).add(.5,0,1.5));
                player.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.COPPER_INGOT));
                c.assertTrue(BabelSystem.repair(player,relay) && BabelSystem.powered(world,bottom),"repair with copper");
            }

            private void standBelow() {
                player.setPosition(Vec3d.of(bottom).add(2,0,.5));
                player.setVelocity(Vec3d.ZERO);
            }

            private void start(BlockPos pad) {
                previous=player.getPos();
                BabelLift.use(player,pad);
                c.assertTrue(BabelLift.active(player),"powered lift must start at "+pad+" from "+previous);
            }

            private void checkArrival(BlockPos pad) {
                c.assertTrue(player.getPos().squaredDistanceTo(Vec3d.of(pad).add(2,.36,.5))<.06
                        && player.getVelocity().lengthSquared()<.01 && player.fallDistance==0,
                        "ride ends above correct solid landing at "+pad+" actual="+player.getPos());
            }

            private void close() {
                if (player!=null) player.discard();
                world.setBlockState(relay,Blocks.AIR.getDefaultState(),2);
                chunks.close();
            }
        });
    }
}
