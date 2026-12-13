package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity;
import com.terminaldetector.drmd.world.subspace.SubspaceGate;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class SubspaceGateGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "subspace-crossing", tickLimit = 200)
    public void spinningHullReturnsThroughBothNativeFaces(TestContext c) {
        var world = c.getWorld();
        var entry = new BlockPos(1433000,184,1433000);
        var exit = entry.add(128,16,0);
        var obstruction = exit.add(2,-2,1);
        var near = new AiFixtureChunks(world,entry,1);
        var far = new AiFixtureChunks(world,exit,1);
        c.runAtEveryTick(new Runnable() {
            final Vec3 outbound = new Vec3(.22,-.13,6);
            BlockBodyEntity hull;
            Vec3 angularMomentum;
            boolean obstacle, installed, closed;
            int ticks, arrived, reversed, returned;

            @Override public void run() {
                if (closed) return;
                try {
                    world.resetIdleTimeout();
                    c.assertTrue(++ticks<190,"portal round trip stalled at tick "+ticks+" pos="+(hull==null?"not spawned":hull.getPos()));
                    if (hull==null) {
                        if (!near.entityTicking(entry) || !far.entityTicking(exit)) return;
                        setup();
                        return;
                    }
                    c.assertTrue(world.getEntity(hull.getUuid())==hull && hull.isAlive(),"same live hull across both portals");
                    var physics = hull.physics();
                    var expected = reversed==0 ? outbound : outbound.scaled(-1);
                    c.assertTrue(physics.linearVelocity().minus(expected).length()<1e-6
                            && physics.angularMomentum().minus(angularMomentum).length()<1e-6,
                            "opposite faces preserve all three components of velocity and angular momentum");
                    if (arrived==0) {
                        if (Math.abs(hull.getX()-exit.getX())>2) return;
                        checkArrival(exit,1);
                        arrived=ticks;
                    } else if (reversed==0) {
                        c.assertTrue(Math.abs(hull.getX()-exit.getX())<2,"no immediate return from the arrival plane");
                        if (ticks-arrived>=14) {
                            c.assertTrue(hull.getZ()>exit.getZ()+4,"hull travelled clear of the return panel");
                            // Reverse translation only. No teleport, cooldown reset or manual portal dispatch.
                            physics.withLinearVelocity(outbound.scaled(-1));
                            reversed=ticks;
                        }
                    } else if (returned==0) {
                        if (Math.abs(hull.getX()-entry.getX())>2) return;
                        checkArrival(entry,2);
                        returned=ticks;
                    } else if (ticks-returned>=5) {
                        c.assertTrue(hull.getZ()<entry.getZ()-1 && Math.abs(hull.getX()-entry.getX())<2,
                                "inbound velocity carries the hull away from the original entrance");
                        System.out.println("SUBSPACE_CROSSING_PASS outward="+arrived+" return="+returned+" epochs=2");
                        close();
                        c.complete();
                    }
                } catch (Throwable failure) {
                    close();
                    throw failure;
                }
            }

            private void setup() {
                var cold = exit.east(8192);
                var access = WorldAccess.of(world);
                c.assertTrue(access.readIfLoaded(cold).isEmpty() && !SubspaceGate.install(world,entry,cold)
                        && access.readIfLoaded(cold).isEmpty() && world.isAir(entry),"unknown destination must stay unloaded");
                c.assertTrue(SubspaceGate.ready(world,entry,exit),"empty pair in ticking columns");
                obstacle=world.setBlockState(obstruction,Blocks.OBSIDIAN.getDefaultState(),2);
                c.assertTrue(obstacle && !SubspaceGate.ready(world,entry,exit) && !SubspaceGate.install(world,entry,exit)
                        && world.isAir(entry) && world.isAir(exit) && world.getBlockState(obstruction).isOf(Blocks.OBSIDIAN),
                        "far corner of the clearance volume blocks both edits");
                world.setBlockState(obstruction,Blocks.AIR.getDefaultState(),2);
                obstacle=false;
                var occupant=EntityType.ARMOR_STAND.create(world);
                var position=Vec3d.ofBottomCenter(exit.south());
                occupant.setPosition(position);
                try {
                    c.assertTrue(world.spawnEntity(occupant) && !SubspaceGate.install(world,entry,exit)
                            && occupant.getPos().equals(position) && occupant.isAlive()
                            && world.isAir(entry) && world.isAir(exit),"occupied exit cannot displace an entity");
                } finally {
                    occupant.discard();
                }
                installed=SubspaceGate.install(world,entry,exit);
                c.assertTrue(installed && !SubspaceGate.install(world,entry,exit),"installation never overwrites an existing pair");
                checkPanel(entry,Direction.NORTH,exit);
                checkPanel(exit,Direction.SOUTH,entry);
                hull=BlockBodyEntity.createLocal(world,
                        List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN,Blocks.IRON_BLOCK.getDefaultState())),
                        Vec3d.of(entry).add(0,0,-2.5));
                hull.physics().withLinearVelocity(outbound).withAngularVelocity(new Vec3(.2,.15,-.3));
                angularMomentum=hull.physics().angularMomentum();
                c.assertTrue(angularMomentum.lengthSquared()>1e-8,"fixture has genuine angular momentum");
            }

            private void checkPanel(BlockPos pos,Direction face,BlockPos partner) {
                var state=world.getBlockState(pos);
                c.assertTrue(state.get(PortalPanelBlock.FACING)==face && state.get(PortalPanelBlock.LINKED)
                        && state.get(PortalPanelBlock.CHANNEL)==0
                        && world.getBlockEntity(pos) instanceof PortalPanelBlockEntity panel
                        && panel.projectorOwner()==null && panel.isLinked() && partner.equals(panel.getLinkPartnerPos())
                        && world.getRegistryKey().equals(panel.getLinkPartnerDim()),"reciprocal native link at "+pos);
            }

            private void checkArrival(BlockPos at,int epoch) {
                var saved=hull.writeNbt(new NbtCompound()).getCompound("body");
                c.assertTrue(saved.getLong("portalEpoch")==epoch && Math.abs(hull.getY()-at.getY())<2
                        && Math.abs(hull.getZ()-at.getZ())<3,"one crossing at the expected local opening, epoch "+epoch);
            }

            private void close() {
                if (closed) return;
                closed=true;
                try (near; far) {
                    if (hull!=null) hull.discard();
                    if (obstacle) world.setBlockState(obstruction,Blocks.AIR.getDefaultState(),2);
                    if (installed) {
                        world.setBlockState(entry,Blocks.AIR.getDefaultState(),2);
                        world.setBlockState(exit,Blocks.AIR.getDefaultState(),2);
                    }
                }
            }
        });
    }
}
