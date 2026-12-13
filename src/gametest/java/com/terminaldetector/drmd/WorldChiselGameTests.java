package com.terminaldetector.drmd;

import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.WorldChisel;
import com.terminaldetector.drmd.world.micro.TunnelCarving;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.world.sync.DimensionSyncState;
import com.terminaldetector.drmd.world.scar.ScarMapState;
import com.terminaldetector.drmd.world.store.SurfaceIngest;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SectionKey;
import net.minecraft.item.Items;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;
import net.minecraftforge.gametest.GameTestPrefix;

@GameTestPrefix("drmd.supportlossgametests")
public final class WorldChiselGameTests {
    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-fall", tickLimit=1250)
    public void unloadedMeteorWaitsAcrossSaveThenCutsOneSeam(TestContext c) {
        var world = c.getWorld();
        var at = new BlockPos(-144,160,1564080);
        var state = new DimensionSyncState();
        var registries = world.getRegistryManager();
        state.deferLanding(at.getX(), at.getZ(), 3);
        c.assertTrue(!world.isChunkLoaded(at.getX() >> 4, at.getZ() >> 4), "cold landing column");
        state.resolveLandings(world);
        c.assertTrue(state.pendingLandings() == 1 && !world.isChunkLoaded(at.getX() >> 4, at.getZ() >> 4),
                "no load and no consumption while missing");
        var saved = DimensionSyncState.fromNbt(state.writeNbt(new NbtCompound(), registries), registries);
        var lease = AiFixtureChunks.request(world,at,1);
        c.runAtEveryTick(() -> {
            world.resetIdleTimeout();
            if (!lease.entityTicking(at, at.north().west()) && c.getTick()<1200) return;
            var physics = PhysicsProfileState.get(world);
            var old = physics.profile();
            try {
                c.assertTrue(lease.entityTicking(at, at.north().west()), "landing fixture not loaded");
                physics.set(PhysicsProfile.EXPANDED);
                for (var pos : BlockPos.iterate(at.add(-1,-1,-1), at.add(1,0,1)))
                    world.setBlockState(pos.toImmutable(), Blocks.DIRT.getDefaultState(), 2);
                world.setBlockState(at.east(), Blocks.BEDROCK.getDefaultState(), 2);
                // A whole 16x16 rim stays at the same peak even after the fall.
                // The impact lands in the NW corner of this tile on an XYZ seam.
                for (var pos : BlockPos.iterate(at, at.add(15,0,15)))
                    if (world.getBlockState(pos).isAir()) world.setBlockState(pos.toImmutable(), Blocks.DIRT.getDefaultState(), 2);
                int x = at.getX(), z = at.getZ();
                var column = com.terminaldetector.drmd.world.access.CubicAvailability.loadedColumn(world,x >> 4,z >> 4);
                var observations = SurfaceIngest.store();
                SurfaceIngest.onChunkLoad(world, column);
                c.assertTrue(observations.relief(x,z,0)==0 && observations.surfaceY(x,z,0)==161, "flat rim before landing");
                saved.resolveLandings(world);
                SurfaceIngest.onChunkLoad(world, column);
                var tile = observations.peek(SectionKey.of(0, SectionKey.sectionOf(x,0), SectionKey.sectionOf(z,0)));
                var wire = SurfaceSection.fromBytes(tile.toBytes());
                int u = SectionKey.cellInSection(x,0), v = SectionKey.cellInSection(z,0);
                c.assertTrue(wire.surfaceY(u,v)==161 && wire.reliefY(u,v)<161 && (wire.relief(u,v) >>> 16)==0,
                        "landing must change only the NW survey while the rim stands");
                c.assertTrue(saved.pendingLandings()==0 && world.getBlockState(at).isAir(), "missing crater");
                c.assertTrue(world.getBlockState(at.east()).isOf(Blocks.BEDROCK), "protected cell");
                for (var pos : new BlockPos[]{at.west(), at.north(), at.down()})
                    c.assertTrue(world.getBlockEntity(pos) instanceof CarvedBlockEntity b
                            && b.mask()!=0 && Long.bitCount(b.mask())<64, "missing cut at "+pos);
                var after = DimensionSyncState.fromNbt(saved.writeNbt(new NbtCompound(), registries), registries);
                world.setBlockState(at, Blocks.DIRT.getDefaultState(), 2);
                after.resolveLandings(world);
                c.assertTrue(after.pendingLandings()==0 && world.getBlockState(at).isOf(Blocks.DIRT),
                        "replayed into rebuilt cell");
                var markers = new ScarMapState();
                markers.recordLanding(at.getX(), at.getZ());
                c.assertTrue(markers.pendingCount()==0 && markers.size()==1, "coarse duplicate");
                var legacy = ScarMapState.fromNbt(markers.writeNbt(new NbtCompound(), registries), registries);
                legacy.advance(world);
                c.assertTrue(legacy.pendingCount()==0 && world.getBlockState(at).isOf(Blocks.DIRT), "legacy replay");
                var fresh = new ScarMapState();
                fresh.scarBlock(at.getX(), at.getZ());
                var next = ScarMapState.fromNbt(fresh.writeNbt(new NbtCompound(), registries), registries);
                c.assertTrue(next.pendingCount()==1, "missing new ground scar");
                next.advance(world);
                c.assertTrue(next.pendingCount()==0 && world.getBlockState(at).isAir(), "scar did not cut");
                world.setBlockState(at, Blocks.DIRT.getDefaultState(), 2);
                var repaired = ScarMapState.fromNbt(next.writeNbt(new NbtCompound(), registries), registries);
                repaired.scarBlock(at.getX(), at.getZ());
                repaired.advance(world);
                c.assertTrue(repaired.pendingCount()==0 && world.getBlockState(at).isOf(Blocks.DIRT), "repair lost");
                for (var pos : BlockPos.iterate(at, at.add(1,0,1)))
                    if (!pos.equals(at.east())) world.setBlockState(pos.toImmutable(), Blocks.DIRT.getDefaultState(), 2);
                SurfaceIngest.onChunkLoad(world,column);
                c.assertTrue(observations.relief(x,z,0)==0 && observations.reliefY(x,z,0)==161, "orbital repair lost");
                System.out.println("HYRENDER_RELIEF_PASS rim=161 nw="+wire.relief(u,v)+" transmitted=true repair=true");
                System.out.println("HYRENDER_METEOR_PASS cold=true loadForced=false reload=true xyz=true replay=false repairs=true");
                c.complete();
            } finally {
                physics.set(old);
                for (var pos : BlockPos.iterate(at, at.add(15,0,15)))
                    world.setBlockState(pos.toImmutable(), Blocks.AIR.getDefaultState(), 2);
                for (var pos : BlockPos.iterate(at.add(-1,-1,-1), at.add(1,1,1)))
                    world.setBlockState(pos.toImmutable(), Blocks.AIR.getDefaultState(), 2);
                lease.close();
            }
        });
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-world-chisel", tickLimit=1250)
    public void survivalToolUsesWarpedFaceAndOriginalMaterial(TestContext c) {
        var world = c.getWorld();
        var at = new BlockPos(-16,160,1536080);
        var lease = AiFixtureChunks.request(world,at,1);
        c.runAtEveryTick(() -> {
            world.resetIdleTimeout();
            if (!lease.entityTicking(at) && c.getTick()<1200) return;
            var profile = PhysicsProfileState.get(world);
            var initial = profile.profile();
            var player = c.createMockCreativeServerPlayerInWorld();
            try {
                c.assertTrue(lease.entityTicking(at),"admit terrain test");
                profile.set(PhysicsProfile.EXPANDED);
                var data = DescentPlayerData.get(player);
                player.changeGameMode(GameMode.SURVIVAL);
                data.setEnabled(false);
                player.setSneaking(true);
                var pick = Items.IRON_PICKAXE.getDefaultStack();
                player.setStackInHand(Hand.MAIN_HAND,pick);
                player.setYaw(0);
                player.setPitch(0);
                var eye = Vec3d.of(at).add(.43,.55,-2);
                player.setPosition(eye.add(0,player.getY()-player.getEyeY(),0));
                world.setBlockState(at,Blocks.STONE.getDefaultState(),2);
                var key = world.getRegistryKey().getValue();
                var request = new BodyBlockInteraction.Precision(key,false,data.portalEpoch(),null,at,
                        WorldChisel.revision(world,at));
                c.assertTrue(BodyBlockInteraction.receivePrecision(player,request),"first rounded stone hit");
                var rock = (CarvedBlockEntity)world.getBlockEntity(at);
                c.assertTrue(rock.organic() && Long.bitCount(rock.mask())==63 && pick.getDamage()==1,
                        "one cell on a smooth surface");
                var ray = new Vec3d(0,0,1);
                var context = new RaycastContext(eye,eye.add(0,0,4),
                        RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,player);
                var hit = world.raycast(context);
                c.assertTrue(!WorldChisel.cut(player,hit,ray,request.revision()),"stale intact state");
                c.assertTrue(WorldChisel.cut(player,hit,ray,WorldChisel.revision(world,at))
                        && Long.bitCount(rock.mask())==62,"second hit advances into the cut");
                world.setBlockState(at,Blocks.DIRT.getDefaultState(),2);
                var soil = WorldChisel.revision(world,at);
                c.assertTrue(!WorldChisel.toolMatches(player,at),"wrong tool for soil");
                player.setStackInHand(Hand.MAIN_HAND,Items.IRON_SHOVEL.getDefaultStack());
                c.assertTrue(WorldChisel.cut(player,world.raycast(context),ray,soil),"shovel cuts dirt");
                world.setBlockState(at,Blocks.OAK_PLANKS.getDefaultState(),2);
                player.setStackInHand(Hand.MAIN_HAND,Items.IRON_AXE.getDefaultStack());
                c.assertTrue(!WorldChisel.cut(player,world.raycast(context),ray,soil),"reject changed material");
                c.assertTrue(WorldChisel.cut(player,world.raycast(context),ray,WorldChisel.revision(world,at))
                        && ((CarvedBlockEntity)world.getBlockEntity(at)).transferableRigid(),"carved planks can detach");
                world.setBlockState(at,Blocks.BARREL.getDefaultState(),2);
                c.assertTrue(WorldChisel.revision(world,at)<0,"functional block excluded");
                System.out.println("HYRENDER_WORLD_PICK_PASS rock=62/64 shovel=true axe=true stale=true");
                c.complete();
            } finally {
                profile.set(initial);
                player.discard();
                world.setBlockState(at,Blocks.AIR.getDefaultState(),2);
                lease.close();
            }
        });
    }
    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-cold-stroke", tickLimit=1250)
    public void coldBoreCompletesAfterBudgetPauseAcrossXYZ(TestContext c) {
        var world = c.getWorld();
        var at = new BlockPos(-16,208,1536080);
        var lease = AiFixtureChunks.request(world,at,1);
        var start = Vec3d.ofCenter(at);
        var axis = new Vec3d(0,0,1);
        var eye = start.add(0,0,-6);
        var operator = new net.minecraft.server.network.ServerPlayerEntity[1];
        int[] changed = {0};
        c.runAtEveryTick(() -> {
            world.resetIdleTimeout();
            if (!lease.entityTicking(at) && c.getTick()<1200) return;
            boolean done = false;
            try {
                c.assertTrue(c.getTick()<1230 && lease.entityTicking(at),"cold bore has a bounded completion");
                if (operator[0]==null) {
                    operator[0] = c.createMockCreativeServerPlayerInWorld();
                    operator[0].setPosition(eye.add(0,-1.62,0));
                    for (var floor : BlockPos.iterate(at.add(-3,-4,-3),at.add(3,-4,5)))
                        world.setBlockState(floor,Blocks.BEDROCK.getDefaultState(),2);
                    for (var p : BlockPos.iterate(at.add(-3,-3,-3),at.add(3,3,5)))
                        world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),2);
                }
                var hit = world.raycast(new RaycastContext(eye,eye.add(0,0,14),
                        RaycastContext.ShapeType.OUTLINE,RaycastContext.FluidHandling.NONE,operator[0]));
                var pulse = TunnelCarving.held(world,operator[0],eye,axis,hit,3,6);
                c.assertTrue(pulse.changes()<=128 && Math.abs(pulse.surface().z-(at.getZ()-3))<1e-7,
                        "bounded edits, unchanged working face on continuation, before=" + changed[0]
                                + " result=" + pulse + " ray=" + hit.getType() + " at " + hit.getPos()
                                + " alive=" + operator[0].isAlive());
                if (changed[0]==0) {
                    c.assertTrue(pulse.pending() && pulse.changes()==128,"first pulse reaches the write budget");
                    c.assertTrue(TunnelCarving.held(world,operator[0],eye,axis,hit,3,6).changes()==0,
                            "a second request cannot evade the world budget");
                }
                changed[0]+=pulse.changes();
                if (pulse.pending()) return;
                c.assertTrue(changed[0]>128 && world.getBlockState(at.north(3)).isAir()
                        && world.getBlockState(at.south(5)).isAir()
                        && world.getBlockState(at.add(3,3,0)).isOf(Blocks.IRON_BLOCK)
                        && world.getBlockEntity(at.add(-3,0,0)) instanceof CarvedBlockEntity rim
                        && rim.mask()!=0 && rim.mask()!=-1L,"real tunnel and partial rim across all three cube axes");
                System.out.println("HYRENDER_COLD_BORE_PASS changes="+changed[0]+" resumed=true xyz=true");
                c.complete();
                done=true;
            } catch (Throwable error) {
                done=true;
                throw error;
            } finally {
                if (done) {
                    if (operator[0]!=null) {
                        TunnelCarving.stop(world,operator[0]);
                        operator[0].discard();
                    }
                    lease.close();
                }
            }
        });
    }
}
