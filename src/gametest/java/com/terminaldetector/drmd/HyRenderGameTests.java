package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.compat.CubicDhProjection;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyShapeCodec;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.world.contraption.CreateAssembly;
import com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.util.Hand;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.MicroStore;
import net.minecraft.block.Blocks;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.block.ShapeContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.Map;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

/** World, local-frame and structural checks on real quarter-cell edits. */
@GameTestPrefix("drmd.supportlossgametests")
public final class HyRenderGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-guide")
    public void survivalGuideAndGrip(TestContext c) {
        new ItemResourceGameTests().blockBodyGuideAndControlCoreCanBeCrafted(c);
    }

    private static final long TUNNEL = MicroGrid.build((x,y,z) -> y >= 1 && y <= 2 && z >= 1 && z <= 2);

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="hyrender-large-hull")
    public void deepBoreAcrossSectionBoundaryKeepsRemoteMeshesAndCollision(TestContext c) {
        var cells=new java.util.ArrayList<BlockBodyEntity.Cell>();
        var target=new BlockPos(15,0,7);
        for(int x=0;x<=32;x++) for(int z=0;z<16;z++) {
            var pos=new BlockPos(x,0,z);
            var cut=!pos.equals(target)&&(x<32||z==0)?new CellSnapshot(~TUNNEL,1,1):null;
            cells.add(new BlockBodyEntity.Cell(pos,Blocks.BRICKS.getDefaultState(),cut));
        }
        var hull=BlockBodyEntity.createLocal(c.getWorld(),cells,Vec3d.of(c.getAbsolutePos(new BlockPos(1,120,1))));
        try {
            var remote=cells.get(512);
            var remoteMesh=hull.surface(remote);
            var bvh=hull.colliderSection(remote.pos()).orElseThrow();
            var across=cells.get(16*16+7);
            var previous=hull.surface(across);
            var start=new Vec3(-1,.5,7.5);
            var end=new Vec3(31.99,.5,7.5);
            c.assertTrue(hull.surface(cells.get(16*2+7))==hull.surface(cells.get(16*3+7)),
                    "identical local cut neighbourhoods share their geometry");
            c.assertTrue(remoteMesh!=null && previous!=null && hull.collider().raycast(start,end).isPresent(),
                    "a final brick separates the two halves of a thirty-two block bore");
            c.assertTrue(hull.cutLocalBlock(target,hull.shapeRevision(),TUNNEL),"cut number 513");
            c.assertTrue(hull.surface(remote)==remoteMesh && hull.colliderSection(remote.pos()).orElseThrow()==bvh
                    && hull.surface(across)!=previous && hull.collider().raycast(start,end).isEmpty(),
                    "both sides of the seam update without rebaking the distant hull");
        } finally {hull.discard();}
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-material", tickLimit=200)
    public void engineeredStoneRetainsItsOpeningAndRevision(TestContext c) {
        var world = c.getWorld();
        var entry = new BlockPos(-1, 128, 1536080);
        var exit = entry.east();
        var chunks = new AiFixtureChunks(world, entry, 1);
        c.runAtEveryTick(() -> {
            try {
                c.assertTrue(c.getTick() < 190, "timed out loading both sides of the material test");
                if (!chunks.entityTicking(entry, exit)) return;
                var stone = Blocks.STONE.getDefaultState();
                var rigid = OrganicMaterials.rigid(stone);
                var rock = entry.south(4);
                world.setBlockState(rock, OrganicMaterials.intact(stone), 2);
                c.assertTrue(world.getBlockState(rock).getCollisionShape(world, rock).getBoundingBox().minX > 0,
                        "the same stone as isolated natural terrain has a rounded profile");
                for (var p : java.util.List.of(entry,exit)) {
                    world.setBlockState(p.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    world.setBlockState(p, rigid, 2);
                }
                assertPassage(c, entry, entry);
                cutAndReload(c, entry, 101);
                assertPassage(c, entry, exit);
                cutAndReload(c, exit, 102);
                assertPassage(c, entry, null);
                assertRim(c, entry, 4);
                assertRim(c, exit, 5);
                System.out.println("HYRENDER_EDIT_PASS blocks=2 material=stone seamX=0 remaining=48/64"
                        + " collision=true raycast=true mesh=true forgeSnapshot=true nbt=true replayRejected=true migration=true unknownRetained=true");
                verifySightChanges(c, entry, exit);
                verifyCubicDhProjection(c, entry.west(4).up());
                GrappleAnchorChecks.verify(c, new BlockPos(6, 136, 1536088));
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-transfer", tickLimit=200)
    public void carvedBlockBecomesAMovingShell(TestContext c) {
        var world = c.getWorld();
        var source = new BlockPos(-10, 164, 1536086);
        var landing = source.east(5);
        var chunks = new AiFixtureChunks(world, source, 1);
        c.runAtEveryTick(() -> {
            try {
                c.assertTrue(c.getTick() < 190, "waiting for transfer fixture");
                if (!chunks.entityTicking(source, landing)) return;
                var piece = cut(c, source, TUNNEL, 301);
                var snapshot = piece.geometry();
                var shell = BlockBodyEntity.assembleSelection(world, Map.of(source, world.getBlockState(source)));
                try {
                    c.assertTrue(world.getBlockState(source).isAir() && world.getBlockEntity(source) == null
                            && !MicroStore.get(world).isDamaged(source), "static ownership must leave with the material");
                    shell.physics().withRotation(new Quat(.2, .3, .4, .7).normalized())
                            .withLinearVelocity(new Vec3(2, 1, -.5)).withAngularVelocity(new Vec3(.5, -.4, .3));
                    var before = shell.getPos();
                    shell.tick();
                    c.assertTrue(before.distanceTo(shell.getPos()) > .01, "shell advanced in flight");
                    assertShell(c, shell, snapshot);
                    // With backing installed, the first occupied cell is behind the tunnel.
                    var backing = BlockPos.ORIGIN.east();
                    c.assertTrue(shell.setLocalBlock(backing, Blocks.IRON_BLOCK.getDefaultState()), "install backing");
                    var access = new BlockBodyWorldAccess(shell);
                    var through = access.raycastBlockBody(shell.localToWorld(new Vec3d(-1,.5,.5)),
                            shell.localToWorld(new Vec3d(3,.5,.5)));
                    c.assertTrue(through.isPresent() && through.get().localBlock().equals(backing)
                            && Math.abs(through.get().fraction() - .5) < 1e-7, "opening must reveal the backing cell");
                    c.assertTrue(access.breakLocalBlock(backing), "remove backing");
                    assertShell(c, shell, snapshot);

                    var saved = new NbtCompound();
                    c.assertTrue(shell.saveSelfNbt(saved), "save the actual moving entity");
                    var velocity = shell.physics().linearVelocity();
                    var spin = shell.physics().angularMomentum();
                    shell.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    var loaded = EntityType.loadEntityWithPassengers(saved, world, entity -> entity);
                    c.assertTrue(loaded instanceof BlockBodyEntity && world.spawnEntity(loaded),
                            "normal entity codec and server admit one restored shell");
                    var restored = (BlockBodyEntity) loaded;
                    try {
                        c.assertTrue(shell.getUuid().equals(restored.getUuid())
                                && velocity.minus(restored.physics().linearVelocity()).length() < 1e-8
                                && spin.minus(restored.physics().angularMomentum()).length() < 1e-8,
                                "save preserves identity, translation and spin");
                        assertShell(c, restored, snapshot);
                        var centre = new Vec3(landing.getX()+.5, landing.getY()+.5, landing.getZ()+.5);
                        c.assertTrue(restored.resolveContactPose(centre, new Quat(0,1,0,1).normalized()),
                                "unobstructed quarter-turn landing");
                        world.setBlockState(landing.down(), Blocks.BEDROCK.getDefaultState(), 2);
                        world.setBlockState(landing, Blocks.GLASS.getDefaultState(), 2);
                        boolean blocked = false;
                        try { restored.disassemble(); }
                        catch (IllegalArgumentException obstruction) { blocked = true; }
                        c.assertTrue(blocked && !restored.isRemoved() && snapshot.equals(restored.localCut(BlockPos.ORIGIN))
                                && world.getBlockState(landing).isOf(Blocks.GLASS), "obstructed landing leaves both owners intact");
                        world.setBlockState(landing, Blocks.AIR.getDefaultState(), 2);
                        restored.disassemble();
                        long rotatedOpening = MicroGrid.build((x,y,z) -> x >= 1 && x <= 2 && y >= 1 && y <= 2);
                        c.assertTrue(restored.isRemoved() && world.getBlockState(source).isAir()
                                && world.getBlockEntity(landing) instanceof CarvedBlockEntity landed
                                && landed.source().isOf(Blocks.STONE) && landed.authoredRigid()
                                && landed.geometry().equals(new CellSnapshot(~rotatedOpening, snapshot.revision(), snapshot.lastOperation()))
                                && MicroStore.get(world).mask(landing) == landed.mask(),
                                "landing moves the 48 occupied voxels once and rotates the aperture from X to Z");
                        c.assertTrue(world.getEntitiesByClass(ItemEntity.class, Box.enclosing(source, landing).expand(2),
                                Entity::isAlive).isEmpty(), "no duplicate item drops during transfer");
                    } finally {
                        if (!restored.isRemoved()) restored.discard();
                    }
                } finally {
                    if (!shell.isRemoved()) shell.discard();
                }
                splitBridge(c,source.up(5));
                System.out.println("HYRENDER_TRANSFER_PASS mass=0.75 channel=48/64 motion=true ccd=true"
                        + " interiorRay=true backing=true entityReload=true landingAxis=Z");
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-flight", tickLimit=1250)
    public void tunnelThroughMovingMasonryRevealsBackingAfterReload(TestContext c) {
        var at = new BlockPos(-9, 228, 1536087);
        withFlightRegion(c, at, () -> {
            var world = c.getWorld();
            var front = BlockPos.ORIGIN;
            var back = front.east();
            var body = BlockBodyEntity.createLocal(world, java.util.List.of(
                    new BlockBodyEntity.Cell(front, Blocks.BRICKS.getDefaultState()),
                    new BlockBodyEntity.Cell(back, Blocks.IRON_BLOCK.getDefaultState())),
                    Vec3d.of(at), new Quat(.2,.3,.4,.7).normalized(),
                    new Vec3d(2,1,-.5), new Vec3d(.5,-.4,.3));
            var origin = body.getPos();
            body.tick();
            c.assertTrue(origin.distanceTo(body.getPos()) > .01, "hull is in flight before carving");
            var revision = body.shapeRevision();
            c.assertTrue(!body.cutLocalBlock(front, revision, 0)
                    && !body.cutLocalBlock(front, revision, MicroGrid.FULL)
                    && !BlockBodyEntity.canCutMaterial(Blocks.COPPER_BLOCK.getDefaultState())
                    && !body.cutLocalBlock(front.up(), revision, TUNNEL)
                    && body.shapeRevision() == revision && body.localCut(front) == null,
                    "reject empty edit, whole block, oxidising copper and empty space without mutation");
            var heldPoint = body.localToWorld(new Vec3d(1.5,.5,.5));
            var heldSpeed = body.surfaceVelocityAt(heldPoint);
            var entrance = TUNNEL & MicroGrid.build((x,y,z) -> x < 2);
            var server = world.getServer();
            server.getCommandManager().executeWithPrefix(server.getCommandSource().withWorld(world),
                    "d6body cut " + body.getUuid() + " 0 0 0 1 2 2 0 1 1");
            c.assertTrue(body.shapeRevision() > revision && body.localCut(front) != null
                    && body.localCut(front).mask() == ~entrance, "reversed local corners open a blind recess");
            var blind = new BlockBodyWorldAccess(body).raycastBlockBody(body.localToWorld(new Vec3d(-1,.5,.5)),
                    body.localToWorld(new Vec3d(3,.5,.5))).orElseThrow();
            c.assertTrue(blind.localBlock().equals(front) && Math.abs(blind.localPoint().x() - .5) < 1e-7,
                    "recess still stops the ray halfway through the first block");
            long next = body.shapeRevision();
            var partial = body.localCut(front);
            c.assertTrue(!body.cutLocalBlock(front, revision, TUNNEL)
                    && !body.cutLocalBlock(front, next, entrance)
                    && !body.cutLocalBlock(front, next, partial.mask())
                    && body.shapeRevision() == next && partial.equals(body.localCut(front)),
                    "reject stale hit, replay and erasing the last material");
            c.assertTrue(body.cutLocalBlock(front, next, TUNNEL) && body.shapeRevision() > next
                    && body.localCut(front).revision() > partial.revision()
                    && body.localCut(front).mask() == ~TUNNEL, "overlapping cut removes only newly hit matter");
            c.assertTrue(body.localToWorld(new Vec3d(1.5,.5,.5)).distanceTo(heldPoint) < 1e-7
                    && heldSpeed.distanceTo(body.surfaceVelocityAt(heldPoint)) < 1e-7,
                    "mass rebasing keeps the moving backing point and its world velocity");
            assertFlightBore(c, body);
            var saved = new NbtCompound();
            c.assertTrue(body.saveSelfNbt(saved), "save the cut hull and its motion");
            var cut = body.localCut(front);
            long finalRevision = body.shapeRevision();
            var spin = body.physicsAngularVelocity();
            body.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var loaded = EntityType.loadEntityWithPassengers(saved, world, entity -> entity);
            c.assertTrue(loaded instanceof BlockBodyEntity && world.spawnEntity(loaded), "reload cut hull");
            var restored = (BlockBodyEntity) loaded;
            c.assertTrue(restored.getUuid().equals(body.getUuid()) && cut.equals(restored.localCut(front))
                    && restored.shapeRevision() == finalRevision
                    && restored.physicsAngularVelocity().distanceTo(spin) < 1e-7
                    && restored.surfaceVelocityAt(heldPoint).distanceTo(heldSpeed) < 1e-7,
                    "hull identity, cut receipt, shape revision and material velocity survive NBT");
            assertFlightBore(c, restored);
            c.assertTrue(restored.cutLocalBlock(back, restored.shapeRevision(), TUNNEL)
                    && restored.localCut(back).mask() == ~TUNNEL
                    && Math.abs(restored.physicsMass()-1.5) < 1e-8,
                    "iron loses exactly the second quarter block");
            var channel = new BlockBodyWorldAccess(restored);
            c.assertTrue(channel.raycastBlockBody(restored.localToWorld(new Vec3d(-1,.5,.5)),
                            restored.localToWorld(new Vec3d(3,.5,.5))).isEmpty()
                    && channel.raycastBlockBody(restored.localToWorld(new Vec3d(3,.875,.5)),
                            restored.localToWorld(new Vec3d(-1,.875,.5))).orElseThrow().localBlock().equals(back),
                    "the bore goes through both materials while the iron rim still blocks a ray");
            restored.discard();
            c.assertTrue(world.getEntitiesByClass(BlockBodyEntity.class, new Box(at).expand(4), Entity::isAlive).isEmpty(),
                    "no fragment or duplicate owner for a through-hole");
            MovingPickChecks.verify(c, at);
            System.out.println("HYRENDER_FLIGHT_PASS command=true channel=48/64 mass=1.5 backing=true metalCut=true collision=true"
                    + " staleRejected=true reload=true");
        });
    }

    private static void assertFlightBore(TestContext c, BlockBodyEntity body) {
        var access = new BlockBodyWorldAccess(body);
        var hit = access.raycastBlockBody(body.localToWorld(new Vec3d(-1,.5,.5)),
                body.localToWorld(new Vec3d(3,.5,.5))).orElseThrow();
        c.assertTrue(hit.localBlock().equals(BlockPos.ORIGIN.east()) && Math.abs(hit.fraction()-.5) < 1e-7
                && hit.revision() == body.shapeRevision() && body.getLocalBlock(hit.localBlock()).isOf(Blocks.IRON_BLOCK)
                && body.getLocalBlock(BlockPos.ORIGIN).isOf(Blocks.BRICKS)
                && Math.abs(body.physicsMass()-1.75) < 1e-8, "ray reaches iron behind the spinning brick");
        var p = body.localToWorld(new Vec3d(.5,.5,.5));
        var centre = new Vec3(p.x,p.y,p.z);
        var small = new OrientedBox(centre, new Vec3(.2,.2,.2), body.rotation());
        var large = new OrientedBox(centre, new Vec3(.3,.3,.3), body.rotation());
        c.assertTrue(access.queryBodyCollision(small,0).isEmpty() && !access.queryBodyCollision(large,0).isEmpty(),
                "updated rotating collider admits a 0.4 probe and rejects 0.6");
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-fracture", tickLimit=1250)
    public void cutInFlightSeparatesOnlyUnbracedMovingMaterial(TestContext c) {
        var at = new BlockPos(-9, 240, 1536087);
        withFlightRegion(c, at, () -> {
            var world = c.getWorld();
            var area = new Box(at).expand(4);
            var local = BlockPos.ORIGIN;
            var cell = new BlockBodyEntity.Cell(local, Blocks.STONE_BRICKS.getDefaultState());
            var turn = new Quat(.3,.1,-.4,.8).normalized();
            var drift = new Vec3d(.6,.3,-.4);
            var spin = new Vec3d(.4,.5,.7);
            long slot = MicroGrid.build((x,y,z) -> y == 1);
            var body = BlockBodyEntity.createLocal(world, java.util.List.of(cell), Vec3d.of(at), turn, drift, spin);
            var top = body.localToWorld(new Vec3d(.5,.75,.5));
            var foot = body.localToWorld(new Vec3d(.5,.125,.5));
            var topSpeed = body.surfaceVelocityAt(top);
            var footSpeed = body.surfaceVelocityAt(foot);
            c.assertTrue(body.cutLocalBlock(local, body.shapeRevision(), slot), "split a spinning stone brick");
            var parts = world.getEntitiesByClass(BlockBodyEntity.class, area, e -> e != body && e.isAlive());
            c.assertTrue(parts.size() == 1 && !body.isRemoved(), "one original body and one fragment");
            var fragment = parts.getFirst();
            c.assertTrue(body.localCut(local).mask() == 0xffffffff00000000L
                    && fragment.localCut(local).mask() == 0xffffL
                    && fragment.getLocalBlock(local).isOf(Blocks.STONE_BRICKS)
                    && Math.abs(body.physicsMass()-.5) < 1e-8 && Math.abs(fragment.physicsMass()-.25) < 1e-8,
                    "the larger upper half retains identity, only the removed layer is lost");
            c.assertTrue(body.physicsCentre().distanceTo(top) < 1e-7 && fragment.physicsCentre().distanceTo(foot) < 1e-7
                    && body.physicsVelocity().distanceTo(topSpeed) < 1e-7
                    && fragment.physicsVelocity().distanceTo(footSpeed) < 1e-7
                    && body.physicsAngularVelocity().distanceTo(spin) < 1e-7
                    && fragment.physicsAngularVelocity().distanceTo(spin) < 1e-7,
                    "each centre inherits its own pre-cut world position and velocity, including spin");
            fragment.discard();
            body.discard();
            var brace = new BlockBodyEntity.Cell(local.east(), Blocks.STONE.getDefaultState());
            var joined = BlockBodyEntity.createLocal(world, java.util.List.of(cell,brace), Vec3d.of(at), turn, drift, spin);
            c.assertTrue(joined.cutLocalBlock(local, joined.shapeRevision(), slot)
                    && joined.localCut(local).mask() == ~slot && Math.abs(joined.physicsMass()-1.75) < 1e-8
                    && world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive).size() == 1,
                    "a side block bonds the islands through separate seams in the moving frame");
            c.assertTrue(world.getEntitiesByClass(ItemEntity.class, area, Entity::isAlive).isEmpty(),
                    "no duplicate drops after either cut");
            System.out.println("HYRENDER_FRACTURE_PASS retained=32/64 detached=16/64 mass=0.75"
                    + " centre=true spin=true velocity=true brace=true drops=0");
        });
    }

    /** Request the distant fixture asynchronously, then run all assertions in one server tick. */
    private static void withFlightRegion(TestContext c, BlockPos at, Runnable checks) {
        var world = c.getWorld();
        var chunks = AiFixtureChunks.request(world, at, 1);
        c.runAtEveryTick(() -> {
            world.resetIdleTimeout();
            if (!chunks.entityTicking(at) && c.getTick() < 1200) return;
            try {
                c.assertTrue(chunks.entityTicking(at), "waiting for in-flight masonry fixture");
                checks.run();
                c.complete();
            } finally {
                for (var body : world.getEntitiesByClass(BlockBodyEntity.class,new Box(at).expand(4),Entity::isAlive))
                    body.discard();
                chunks.close();
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-construction", tickLimit=200)
    public void timberAndConcreteShareAChannelAcrossOwners(TestContext c) {
        var world = c.getWorld();
        var plank = new BlockPos(-1, 176, 1536086);
        var concrete = plank.east();
        var chunks = new AiFixtureChunks(world, plank, 1);
        c.runAtEveryTick(() -> {
            try {
                c.assertTrue(c.getTick() < 190, "waiting for both construction cells");
                if (!chunks.entityTicking(plank, concrete)) return;
                var timber = Blocks.SPRUCE_PLANKS.getDefaultState();
                var shell = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
                c.assertTrue(CarvedBlock.timber(timber) && !CarvedBlock.timber(shell)
                        && CarvedBlock.timber(Blocks.BAMBOO_PLANKS.getDefaultState())
                        && CarvedBlock.constructionMaterial(Blocks.DEEPSLATE_TILES.getDefaultState())
                        && !CarvedBlock.constructionMaterial(Blocks.STONE.getDefaultState())
                        && !CarvedBlock.rigidMaterial(Blocks.GRAY_CONCRETE_POWDER.getDefaultState())
                        && !CarvedBlock.rigidMaterial(Blocks.OAK_SLAB.getDefaultState())
                        && !CarvedBlock.rigidMaterial(Blocks.OAK_LOG.getDefaultState()),
                        "only inert standard sprites; no powder, partial forms or oriented logs");
                for (var p : java.util.List.of(plank, concrete)) {
                    world.setBlockState(p.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    world.setBlockState(p, p.equals(plank) ? timber : shell, 2);
                }
                var piece = CarvedBlock.replace(world, plank, timber, ~TUNNEL);
                c.assertTrue(piece != null && piece.transferableRigid(), "plank accepts a rigid partial shape");
                assertSnapshot(c, plank, piece);
                assertPassage(c, plank, concrete);

                var body = BlockBodyEntity.assembleSelection(world, Map.of(plank, world.getBlockState(plank), concrete, shell));
                try {
                    c.assertTrue(Math.abs(body.physicsMass() - (0.375 * .75 + 1.125)) < 1e-8,
                            "density measured on the actual retained material");
                    c.assertTrue(body.cutLocalBlock(BlockPos.ORIGIN.east(), body.shapeRevision(), TUNNEL),
                            "continue the bore into concrete in the local grid");
                    c.assertTrue(Math.abs(body.physicsMass() - 1.125) < 1e-8
                            && Math.abs(body.localCentre().x() - 1.25) < 1e-8, "mass and centroid follow the different densities");
                    var origin = body.localToWorld(new Vec3d(-.5,.5,.5));
                    var end = body.localToWorld(new Vec3d(2.5,.5,.5));
                    c.assertTrue(new BlockBodyWorldAccess(body).raycastBlockBody(origin,end).isEmpty(), "aligned opening on board");
                    var saved = new NbtCompound();
                    c.assertTrue(body.saveSelfNbt(saved), "save mixed-material panel");
                    body.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    var restored = EntityType.loadEntityWithPassengers(saved, world, entity -> entity);
                    c.assertTrue(restored instanceof BlockBodyEntity && world.spawnEntity(restored), "reload mixed panel");
                    body = (BlockBodyEntity) restored;
                    c.assertTrue(Math.abs(body.physicsMass() - 1.125) < 1e-8
                            && new BlockBodyWorldAccess(body).raycastBlockBody(origin,end).isEmpty(), "reload retains opening and mass");
                    body.disassemble();
                    for (var p : java.util.List.of(plank, concrete)) {
                        c.assertTrue(world.getBlockEntity(p) instanceof CarvedBlockEntity cell
                                && cell.transferableRigid() && cell.mask() == ~TUNNEL
                                && cell.source().equals(p.equals(plank) ? timber : shell), "land the exact original palette");
                        assertSnapshot(c, p, (CarvedBlockEntity) world.getBlockEntity(p));
                    }
                    assertPassage(c, plank, null);
                    assertRim(c, plank, 4);
                    assertRim(c, concrete, 5);
                } finally {
                    if (!body.isRemoved()) body.discard();
                }
                verifyLegacyMass(c);
                System.out.println("HYRENDER_CONSTRUCTION_PASS timber=true concrete=true seamX=0 reload=true legacySpin=true mass=1.125");
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-glass")
    public void oldGlazingRetainsItsWorldMotionAfterDensityChange(TestContext c) {
        var saved=new NbtCompound();
        saved.putInt("materialMassVersion",1);
        saved.put("shape",BodyShapeCodec.write(java.util.List.of(
                new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.GLASS.getDefaultState()),
                new BlockBodyEntity.Cell(BlockPos.ORIGIN.east(), Blocks.IRON_BLOCK.getDefaultState()))));
        var pose=new NbtCompound();
        pose.putDouble("qw",1);
        pose.putDouble("lz",5.0/12);
        pose.putDouble("vx",2);
        saved.put("body",pose);
        for (int i=0;i<2;i++) {
            var hull=ModEntities.BLOCK_BODY.create(c.getWorld());
            try {
                hull.readNbt(saved);
                var point=hull.localToWorld(new Vec3d(1,.5,.5));
                c.assertTrue(Math.abs(hull.physicsMass()-1.5)<1e-8
                        && Math.abs(hull.localCentre().x()-7d/6)<1e-8
                        && point.distanceTo(hull.getPos())<1e-8
                        && Math.abs(hull.physics().angularVelocity().z()-.5)<1e-8
                        && hull.surfaceVelocityAt(point).distanceTo(new Vec3d(2,0,0))<1e-8,
                        "density migration retains the old grid, rotation and point velocity");
                c.assertTrue(!hull.cutLocalBlock(BlockPos.ORIGIN,hull.shapeRevision(),TUNNEL)
                        && hull.localCut(BlockPos.ORIGIN)==null,
                        "transparent glass cannot acquire an opaque hull cut");
                saved=hull.writeNbt(new NbtCompound());
                c.assertTrue(saved.getInt("materialMassVersion")==2,"migrate glass once");
            } finally { hull.discard(); }
        }
        c.complete();
    }

    private static void verifyLegacyMass(TestContext c) {
        var saved = new NbtCompound();
        // In the unit-density model this pair has COM at x=1 and Izz=5/6.
        var shape = BodyShapeCodec.write(java.util.List.of(
                new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.SPRUCE_PLANKS.getDefaultState()),
                new BlockBodyEntity.Cell(BlockPos.ORIGIN.east(), Blocks.LIGHT_GRAY_CONCRETE.getDefaultState())));
        saved.put("shape", shape);
        var pose = new NbtCompound();
        pose.putDouble("qw", 1);
        pose.putDouble("lz", 5.0 / 12);
        pose.putDouble("vx", 2);
        pose.putDouble("passengerGravityy", -3);
        pose.putBoolean("gravity", true);
        pose.putBoolean("orbitalConstruction", true);
        saved.put("body", pose);
        for (int pass = 0; pass < 2; pass++) {
            var hull = ModEntities.BLOCK_BODY.create(c.getWorld());
            try {
                hull.readNbt(saved);
                var oldCentre = hull.localToWorld(new Vec3d(1,.5,.5));
                c.assertTrue(oldCentre.distanceTo(hull.getPos()) < 1e-8
                        && hull.surfaceVelocityAt(oldCentre).distanceTo(new Vec3d(2,0,0)) < 1e-8
                        && Math.abs(hull.physics().angularVelocity().z() - .5) < 1e-8
                        && Math.abs(hull.localCentre().x() - 1.25) < 1e-8
                        && hull.physicsGravity() && hull.isOrbitalConstruction() && hull.passengerGravity().y() == -3,
                        "legacy pivot, point velocity, spin and gravity survive density migration and second load");
                saved = hull.writeNbt(new NbtCompound());
                c.assertTrue(saved.getInt("materialMassVersion") == 2, "do not migrate twice");
            } finally {
                hull.discard();
            }
        }
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-masonry", tickLimit=200)
    public void twoVanillaMasonryMaterialsKeepTheirOwnCuts(TestContext c) {
        var world = c.getWorld();
        var wall = new BlockPos(-10, 196, 1536086);
        var chunks = new AiFixtureChunks(world, wall, 1);
        c.runAtEveryTick(() -> {
            try {
                c.assertTrue(c.getTick() < 190, "waiting for masonry fixture");
                if (!chunks.entityTicking(wall, wall.east())) return;
                var sources = java.util.List.of(Blocks.BRICKS, Blocks.STONE_BRICKS);
                var cuts = new java.util.ArrayList<CellSnapshot>();
                var server = world.getServer();
                for (int i = 0; i < sources.size(); i++) {
                    var p = wall.east(i);
                    var state = sources.get(i).getDefaultState();
                    world.setBlockState(p.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    world.setBlockState(p, state, 2);
                    server.getCommandManager().executeWithPrefix(server.getCommandSource().withWorld(world),
                            "d6terrain cut " + p.getX() + " " + p.getY() + " " + p.getZ()
                                    + (i == 0 ? " 0 1 1 3 2 2" : " 0 3 0 3 3 3"));
                    c.assertTrue(world.getBlockEntity(p) instanceof CarvedBlockEntity, "cut vanilla " + state);
                    var piece = (CarvedBlockEntity) world.getBlockEntity(p);
                    long expected = i == 0 ? ~TUNNEL : MicroGrid.build((x,y,z) -> y < 3);
                    c.assertTrue(piece.source().equals(state) && piece.authoredRigid() && !piece.organic()
                            && piece.mask() == expected && piece.geometry().revision() > 0, "rigid shape of " + state);
                    assertSnapshot(c, p, piece);
                    cuts.add(piece.geometry());
                }
                var body = BlockBodyEntity.assembleSelection(world, Map.of(wall, world.getBlockState(wall),
                        wall.east(), world.getBlockState(wall.east())));
                try {
                    c.assertTrue(body.cells().size() == 2 && Math.abs(body.physicsMass() - 1.5) < 1e-8,
                            "two distinct 48/64 shapes contribute 1.5 blocks of material");
                    for (int i = 0; i < sources.size(); i++) {
                        var local = BlockPos.ORIGIN.east(i);
                        c.assertTrue(world.getBlockState(wall.east(i)).isAir()
                                && body.getLocalBlock(local).isOf(sources.get(i))
                                && cuts.get(i).equals(body.localCut(local)), "material follows its own palette entry");
                    }
                    var glass = Blocks.GLASS.getDefaultState();
                    boolean rejected = false;
                    try { new BlockBodyEntity.Cell(BlockPos.ORIGIN, glass, cuts.getFirst()); }
                    catch (IllegalArgumentException expected) { rejected = true; }
                    c.assertTrue(rejected && !CarvedBlock.rigidMaterial(glass)
                            && !CarvedBlock.restoreRigid(world, wall, glass, cuts.getFirst())
                            && world.getBlockState(wall).isAir() && world.getBlockEntity(wall) == null,
                            "unsupported partial material rejected in both owners without occupying the landing");
                    body.disassemble();
                    c.assertTrue(body.isRemoved(), "material no longer owned by the moving body");
                    for (int i = 0; i < sources.size(); i++) {
                        var p = wall.east(i);
                        c.assertTrue(world.getBlockEntity(p) instanceof CarvedBlockEntity landed
                                && landed.source().isOf(sources.get(i)) && landed.authoredRigid()
                                && cuts.get(i).equals(landed.geometry()) && MicroStore.get(world).mask(p) == landed.mask(),
                                "landing restores distinct vanilla materials, openings and revisions");
                    }
                } finally {
                    if (!body.isRemoved()) body.discard();
                }
                System.out.println("HYRENDER_MASONRY_PASS bricks=true stoneBricks=true mass=1.5 landing=true glassRejected=true");
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-islands", tickLimit=200)
    public void horizontalCutSeparatesOnlyTheUnanchoredPart(TestContext c) {
        var world = c.getWorld();
        var pillar = new BlockPos(-10, 204, 1536086);
        var clamped = pillar.east(5);
        var chunks = new AiFixtureChunks(world, pillar, 1);
        var area = Box.enclosing(pillar, clamped).expand(2);
        long gap = MicroGrid.build((x,y,z) -> y == 1);
        long bottom = MicroGrid.build((x,y,z) -> y == 0);
        long top = MicroGrid.build((x,y,z) -> y > 1);
        long[] start = {-1};
        BlockBodyEntity[] owner = {null};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick() < 190, "waiting for island fixture");
                if (start[0] < 0) {
                    if (!chunks.entityTicking(pillar, clamped)) return;
                    c.assertTrue(PhysicsProfileState.expanded(world), "Expanded physics required");
                    world.setBlockState(pillar.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    world.setBlockState(clamped.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    world.setBlockState(clamped.up(), Blocks.BEDROCK.getDefaultState(), 2);
                    cut(c, pillar, gap, 501);
                    cut(c, clamped, gap, 502);
                    start[0] = world.getTime();
                    return;
                }
                long elapsed = world.getTime() - start[0];
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive);
                c.assertTrue(world.getBlockEntity(clamped) instanceof CarvedBlockEntity fixed
                        && fixed.mask() == ~gap, "two independently supported parts stay in the world");
                if (bodies.isEmpty() && owner[0] == null && elapsed < 10) return;
                c.assertTrue(bodies.size() == 1, "exactly one loose island, no duplicate or lost body");
                var part = bodies.getFirst();
                if (owner[0] == null) {
                    owner[0] = part;
                    // The first physics step may already have integrated gravity by the test callback.
                    var expected = new Vec3(pillar.getX()+.5, pillar.getY()+.75, pillar.getZ()+.5);
                    c.assertTrue(part.massPosition().minus(expected).length() < .05,
                            "upper island originates at its own world-space centre");
                }
                c.assertTrue(world.getBlockEntity(pillar) instanceof CarvedBlockEntity anchored
                        && anchored.mask() == bottom && MicroStore.get(world).mask(pillar) == bottom,
                        "the small grounded quarter remains static");
                c.assertTrue(owner[0] == part && part.physicsGravity() && part.cells().size() == 1
                        && part.getLocalBlock(BlockPos.ORIGIN).isOf(Blocks.STONE)
                        && part.localCut(BlockPos.ORIGIN) != null && part.localCut(BlockPos.ORIGIN).mask() == top
                        && Math.abs(part.physicsMass() - .5) < 1e-8, "only the upper half is dynamic");
                if (elapsed < 10) return;
                c.assertTrue(world.getEntitiesByClass(ItemEntity.class, area, Entity::isAlive).isEmpty(),
                        "no duplicate drops when a single block splits");
                part.discard();
                System.out.println("HYRENDER_ISLAND_PASS anchored=16/64 detached=32/64 mass=0.5 clamped=48/64 drops=0");
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                if (owner[0] != null) owner[0].discard();
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-linked", tickLimit=200)
    public void brickCapAndLoadFollowTheSameIslandUnlessTheSideWallBridgesIt(TestContext c) {
        var world = c.getWorld();
        var pillar = new BlockPos(-12, 214, 1536086);
        var braced = pillar.east(6);
        var chunks = new AiFixtureChunks(world, pillar, 1);
        var area = Box.enclosing(pillar, braced).expand(3);
        long[] start = {-1};
        c.runAtEveryTick(() -> {
            try {
                c.assertTrue(c.getTick() < 190, "waiting for linked brick columns");
                if (start[0] < 0) {
                    if (!chunks.entityTicking(pillar, braced)) return;
                    var brick = Blocks.BRICKS.getDefaultState();
                    world.setBlockState(braced.east(), brick, 2);
                    for (var pos : java.util.List.of(pillar, braced)) {
                        world.setBlockState(pos.down(), Blocks.BEDROCK.getDefaultState(), 2);
                        world.setBlockState(pos, brick, 2);
                        world.setBlockState(pos.up(), Blocks.STONE_BRICKS.getDefaultState(), 2);
                        var piece = CarvedBlock.replace(world, pos, brick, MicroGrid.FULL);
                        // The lower, larger part is visited first. Only a second traversal finds the loose cap.
                        long gap = MicroGrid.build((x,y,z) -> y == 2);
                        c.assertTrue(piece != null && piece.submit(new EditRequest(505,
                                piece.geometry().revision(), gap, 0)), "cut the penultimate layer");
                    }
                    var capAndFoot = Map.of(braced, world.getBlockState(braced),
                            braced.up(), world.getBlockState(braced.up()));
                    c.assertTrue(CreateAssembly.ownsGeometry(capAndFoot.get(braced))
                            && !CreateAssembly.ownsGeometry(brick)
                            && CreateAssembly.canTransferCut(world,braced,capAndFoot.get(braced)),
                            "native Create must reject the carrier while BlockBody can read its mask");
                    c.assertTrue(CreateAssembly.checkSelection(world, capAndFoot, braced, braced.up())
                            == CreateAssembly.Selection.DISCONNECTED,
                            "assembly cannot silently weld islands at the same position");
                    var stale = Map.of(braced.east(),capAndFoot.get(braced));
                    c.assertTrue(CreateAssembly.checkSelection(world, stale, braced.east(), braced.east())
                            == CreateAssembly.Selection.LOCKED_CUT && world.getBlockState(braced.east()) == brick,
                            "a stale carrier position must not create a replacement owner");
                    var withBrace = new java.util.HashMap<>(capAndFoot);
                    withBrace.put(braced.east(), brick);
                    c.assertTrue(CreateAssembly.connected(world, withBrace, braced, braced.up()),
                            "including the side brick restores the connection");
                    start[0] = world.getTime();
                    return;
                }
                if (world.getTime() - start[0] < 6) return;
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive);
                c.assertTrue(bodies.size() == 1, "one linked body, with a bypass supporting the second column");
                var body = bodies.getFirst();
                var cap = body.localCut(BlockPos.ORIGIN);
                c.assertTrue(body.cells().size() == 2 && body.getLocalBlock(BlockPos.ORIGIN).isOf(Blocks.BRICKS)
                        && cap != null && cap.mask() == 0xffff000000000000L
                        && body.getLocalBlock(BlockPos.ORIGIN.up()).isOf(Blocks.STONE_BRICKS)
                        && Math.abs(body.physicsMass() - 1.25) < 1e-8, "cap and load move with their combined mass");
                c.assertTrue(world.getBlockEntity(pillar) instanceof CarvedBlockEntity foot
                        && foot.mask() == 0xffffffffL && foot.source().isOf(Blocks.BRICKS)
                        && world.getBlockState(pillar.up()).isAir(), "base remains and load has only one owner");
                c.assertTrue(world.getBlockEntity(braced) instanceof CarvedBlockEntity fixed
                        && fixed.mask() == 0xffff0000ffffffffL && world.getBlockState(braced.east()).isOf(Blocks.BRICKS)
                        && world.getBlockState(braced.up()).isOf(Blocks.STONE_BRICKS), "side wall reconnects the parts");
                body.discard();
                chunks.close();
                System.out.println("HYRENDER_LINKED_PASS base=32/64 cap=16/64 load=1 mass=1.25 sideBridge=true");
                c.complete();
            } catch (Throwable failure) {
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-wrench", tickLimit=200)
    public void wrenchRespectsCuts(TestContext c) {
        var world=c.getWorld();
        var pos=new BlockPos(-7,170,1536086);
        var chunks=new AiFixtureChunks(world,pos,1);
        c.runAtEveryTick(()->{
            c.assertTrue(c.getTick()<190,"waiting for wrench fixture");
            if(!chunks.entityTicking(pos))return;
            var player=c.createMockCreativeServerPlayerInWorld();
            try {
                player.setStackInHand(Hand.MAIN_HAND,ModWorldBlocks.MECHANISM_WRENCH.getDefaultStack());
                player.setPosition(Vec3d.ofCenter(pos).add(0,-1,-2));
                var part=cut(c,pos,MicroGrid.build((x,y,z)->x==3),302).geometry();
                world.setBlockState(pos.east(),Blocks.BRICKS.getDefaultState(),2);
                world.setBlockState(pos.west(),Blocks.BRICKS.getDefaultState(),2);
                c.assertTrue(MechanicalBearingSystem.useWorld(player,pos)
                        && !MechanicalBearingSystem.useWorld(player,pos.east()),"no assembly across empty space");
                c.assertTrue(MechanicalBearingSystem.useWorld(player,pos)
                        && MechanicalBearingSystem.useWorld(player,pos.west()),"wrench joins the supported side");
                var bodies=world.getEntitiesByClass(BlockBodyEntity.class,new Box(pos).expand(3),Entity::isAlive);
                c.assertTrue(bodies.size()==1 && part.equals(bodies.getFirst().localCut(BlockPos.ORIGIN.east()))
                        && world.getBlockState(pos.east()).isOf(Blocks.BRICKS),"wrench transfers only selected matter");
                bodies.getFirst().discard();
                System.out.println("HYRENDER_WRENCH_PASS gapRejected=true connected=true");
                c.complete();
            } finally {
                player.discard();
                chunks.close();
            }
        });
    }

    /** Remove the only bridge over a quarter-block gap while the assembly is spinning. */
    private static void splitBridge(TestContext c, BlockPos origin) {
        var world=c.getWorld();
        var left=BlockPos.ORIGIN;
        var stone=Blocks.STONE.getDefaultState();
        var slot=new CellSnapshot(MicroGrid.build((x,y,z)->x!=3), 7, 99);
        var cells=java.util.List.of(new BlockBodyEntity.Cell(left,stone,slot),
                new BlockBodyEntity.Cell(left.up(),stone),new BlockBodyEntity.Cell(left.east(),stone),
                new BlockBodyEntity.Cell(left.east().up(),stone));
        var body=BlockBodyEntity.createLocal(world,cells,Vec3d.of(origin),Quat.IDENTITY,
                new Vec3d(.5,.75,-.2),new Vec3d(.2,.3,.4));
        var expected=body.surfaceVelocityAt(body.localToWorld(new Vec3d(.375,.5,.5)));
        var area=new Box(origin).expand(3);
        try {
            c.assertTrue(body.setLocalBlock(left.up(),Blocks.AIR.getDefaultState()),"cut the bridge");
            var pieces=world.getEntitiesByClass(BlockBodyEntity.class,area,e->e!=body && e.isAlive());
            c.assertTrue(pieces.size()==1 && body.localCut(left)==null && body.cells().size()==2,
                    "no contact through the missing side, one detached owner");
            var fragment=pieces.getFirst();
            c.assertTrue(slot.equals(fragment.localCut(left)) && fragment.cells().size()==1
                    && Math.abs(fragment.physicsMass()-.75)<1e-8 && Math.abs(body.physicsMass()-2)<1e-8,
                    "preserve 2.75 of 3.75 after removing exactly one block");
            c.assertTrue(expected.distanceTo(fragment.physicsVelocity())<1e-7,
                    "fragment inherits material velocity at its asymmetric centre");
            System.out.println("HYRENDER_SPLIT_PASS remaining=2 fragment=0.75 gap=true spin=true");
        } finally {
            for(var part:world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive))part.discard();
        }
    }

    private static CarvedBlockEntity cut(TestContext c, BlockPos pos, long remove, int id) {
        var world = c.getWorld();
        var rigid = OrganicMaterials.rigid(Blocks.STONE.getDefaultState());
        world.setBlockState(pos, rigid, 2);
        var piece = CarvedBlock.replace(world, pos, rigid, MicroGrid.FULL);
        c.assertTrue(piece != null && piece.submit(new EditRequest(id, piece.geometry().revision(), remove, 0)),
                "commit the initial cut in authored stone");
        return piece;
    }

    private static void assertShell(TestContext c, BlockBodyEntity body, CellSnapshot snapshot) {
        c.assertTrue(body.cells().size() == 1 && snapshot.equals(body.localCut(BlockPos.ORIGIN))
                && Math.abs(body.physicsMass() - .75) < 1e-8, "the carried mask, revision and mass must agree");
        var access = new BlockBodyWorldAccess(body);
        var from = body.localToWorld(new Vec3d(-1,.5,.5));
        var to = body.localToWorld(new Vec3d(2,.5,.5));
        c.assertTrue(body.raycast(from,to).isEmpty() && access.raycastBlockBody(from,to).isEmpty(),
                "no solid box conceals the rotated opening");
        var inside = body.localToWorld(new Vec3d(.5,.5,.5));
        var rim = access.raycastBlockBody(inside,body.localToWorld(new Vec3d(.5,1,.5)));
        c.assertTrue(rim.isPresent() && !rim.get().inside() && Math.abs(rim.get().fraction() - .5) < 1e-7
                && rim.get().localNormal().equals(new Vec3(0,-1,0)), "a ray in the cavity meets its ceiling at y=.75");
        var narrow = new OrientedBox(body.massPosition(), new Vec3(.2,.2,.2), body.rotation());
        var wide = new OrientedBox(body.massPosition(), new Vec3(.3,.3,.3), body.rotation());
        c.assertTrue(access.queryBodyCollision(narrow, 0).isEmpty() && !access.queryBodyCollision(wide, 0).isEmpty(),
                "only the 0.4 m contact probe fits through this 0.5 m opening");
        var start = new Vec3(from.x, from.y, from.z);
        var motion = body.rotation().rotate(new Vec3(3,0,0));
        var drift = body.physics().linearVelocity().scaled(.05);
        for (var probe : java.util.List.of(narrow,wide)) {
            var sweep = body.collisionQuery().sweep(new OrientedBox(start, probe.half(), body.rotation()),
                    motion.plus(drift), drift, false);
            c.assertTrue(sweep.isEmpty() == (probe == narrow), "relative CCD agrees with stationary probes");
        }
    }

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-support", tickLimit=200)
    public void carvedContactSeparatesOnlyWhenGone(TestContext c) {
        var world = c.getWorld();
        var pillar = new BlockPos(-8, 188, 1536088);
        var roof = pillar.up();
        var chunks = new AiFixtureChunks(world, pillar, 1);
        long[] start = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick() < 190, "waiting for a real support loss");
                if (start[0] < 0) {
                    if (!chunks.entityTicking(pillar)) return;
                    c.assertTrue(PhysicsProfileState.expanded(world), "Expanded physics required");
                    world.setBlockState(pillar.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    cut(c, pillar, MicroGrid.build((x,y,z) -> y == 3 && x < 2), 401);
                    world.setBlockState(roof, Blocks.BRICKS.getDefaultState(), 2);
                    start[0] = world.getTime();
                    return;
                }
                long elapsed = world.getTime() - start[0];
                if (elapsed == 6) {
                    c.assertTrue(world.getBlockState(roof).isOf(Blocks.BRICKS), "half contact holds the brick");
                    var piece = (CarvedBlockEntity) world.getBlockEntity(pillar);
                    c.assertTrue(piece != null && piece.submit(new EditRequest(402, piece.geometry().revision(),
                            MicroGrid.build((x,y,z) -> y == 3 && x >= 2), 0)), "remove the last contact patches");
                }
                if (elapsed < 14) return;
                c.assertTrue(world.getBlockEntity(pillar) instanceof CarvedBlockEntity retained
                        && Long.bitCount(retained.mask()) == 48 && world.getBlockState(roof).isAir(),
                        "grounded partial support stays, only the isolated brick transfers");
                var falling = world.getEntitiesByClass(BlockBodyEntity.class, new Box(roof).expand(2), Entity::isAlive);
                c.assertTrue(falling.size() == 1 && falling.getFirst().cells().size() == 1
                        && falling.getFirst().cells().getFirst().state().isOf(Blocks.BRICKS)
                        && falling.getFirst().physicsGravity(), "one physical brick after support loss");
                falling.getFirst().discard();
                System.out.println("HYRENDER_SUPPORT_PASS retained=48/64 contact=8->0 transferred=1");
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                chunks.close();
                throw failure;
            }
        });
    }

    /** Exercise BCC's copied palette contract even when the optional provider is absent. */
    @SuppressWarnings("unchecked")
    private static void verifyCubicDhProjection(TestContext c, BlockPos pos) {
        var world = c.getWorld();
        long wall = MicroGrid.build((x, y, z) -> x == 0);
        var owner = cut(c, pos, ~wall, 129);
        try {
            var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
            var live = chunk.getSectionArray()[chunk.getSectionIndex(pos.getY())].getBlockStateContainer();
            int x = pos.getX() & 15, y = pos.getY() & 15, z = pos.getZ() & 15;
            int cubeY = pos.getY() >> 4, index = cubeY & 3;
            var carrier = live.get(x,y,z);
            var snapshots = (PalettedContainer<BlockState>[]) new PalettedContainer<?>[4];
            snapshots[index] = live;
            CubicDhProjection.apply(chunk, cubeY - index, snapshots);
            c.assertTrue(snapshots[index] == live && live.get(x,y,z) == carrier, "refuse an aliased world palette");
            var original = live.copy();
            snapshots[index] = original;
            CubicDhProjection.apply(chunk, cubeY - index, snapshots);
            var panel = snapshots[index];
            c.assertTrue(panel.get(x,y,z).isOf(Blocks.STONE) && original.get(x,y,z) == carrier
                    && owner.mask() == wall, "quarter-thick panel has full silhouette and source material");

            owner.setMask(1);
            snapshots[index] = live.copy();
            CubicDhProjection.apply(chunk, cubeY - index, snapshots);
            c.assertTrue(snapshots[index].get(x,y,z).isAir() && panel.get(x,y,z).isOf(Blocks.STONE)
                    && live.get(x,y,z) == carrier, "mask-only erosion updates the next copy and preserves earlier data");

            var wet = CarvedBlock.withFluid(carrier, Blocks.WATER.getDefaultState().getFluidState());
            world.setBlockState(pos, wet, 2);
            snapshots[index] = live.copy();
            CubicDhProjection.apply(chunk, cubeY - index, snapshots);
            c.assertTrue(snapshots[index].get(x,y,z).isOf(Blocks.WATER) && live.get(x,y,z) == wet
                    && owner.mask() == 1, "water survives distant reduction of a small remnant");
            System.out.println("HYRENDER_DH_PALETTE_PASS panel=stone residue=air wet=water detached=true");
        } finally {
            world.setBlockState(pos, Blocks.AIR.getDefaultState(), 2);
        }
    }

    private static void verifySightChanges(TestContext c, BlockPos entry, BlockPos exit) {
        var world = c.getWorld();
        var drone = ModEntities.DRONE.create(world);
        var eye = Vec3d.ofCenter(entry).add(-2,0,0);
        drone.setPosition(eye.add(0,-drone.getHeight()*.5,0));
        var target = Vec3d.ofCenter(exit).add(2,0,0);
        var navigation = new com.terminaldetector.drmd.ai.DroneNavigation(drone);
        var wall = (CarvedBlockEntity)world.getBlockEntity(exit);
        var before = wall.geometry();
        c.assertTrue(!navigation.occluded(target), "drone sight through the opening");
        c.assertTrue(wall.submit(new EditRequest(before.nextOperation(),before.revision(),0,TUNNEL)),
                "close without changing the carrier block");
        c.assertTrue(navigation.occluded(target), "cached sight through closed wall");
        var closed = wall.geometry();
        c.assertTrue(wall.submit(new EditRequest(closed.nextOperation(),closed.revision(),TUNNEL,0)),
                "open in the same tick");
        c.assertTrue(!navigation.occluded(target), "new opening must invalidate cover immediately");
        c.assertTrue(wall.geometry().mask()==before.mask(), "opening volume");
        navigation.stop();
        System.out.println("HYRENDER_NAVIGATION_PASS maskOnly=true sameTick=true openClosedOpen=true");
    }

    private static void cutAndReload(TestContext c, BlockPos p, long operation) {
        var world = c.getWorld();
        var piece = CarvedBlock.replace(world, p, world.getBlockState(p), MicroGrid.FULL);
        c.assertTrue(piece != null && piece.authoredRigid() && !piece.organic(), "engineered stone must stay rigid");
        var before = piece.geometry();
        var previous = ForgeTerrainData.at(world,p);
        var edit = new EditRequest(operation, before.revision(), TUNNEL, 0);
        c.assertTrue(piece.submit(edit), "accept a fresh, non-empty edit");
        var committed = piece.geometry();
        c.assertTrue(committed.mask() == ~TUNNEL && Long.bitCount(committed.mask()) == 48
                && committed.revision() == before.revision() + 1 && committed.lastOperation() == operation,
                "commit removes only the 2x2 tunnel and advances one revision");
        c.assertTrue(previous != null && previous.mask() == MicroGrid.FULL && previous.revision() == before.revision(),
                "a pinned Forge snapshot cannot be mutated by a later commit");
        assertSnapshot(c, p, piece);
        var saved = piece.createNbt(world.getRegistryManager());
        var state = world.getBlockState(p);
        world.setBlockState(p, Blocks.AIR.getDefaultState(), 2);
        world.setBlockState(p, state, 2);
        var restored = (CarvedBlockEntity) world.getBlockEntity(p);
        c.assertTrue(restored != null && restored != piece, "reload into a fresh in-world block entity");
        restored.read(saved, world.getRegistryManager());
        c.assertTrue(restored.geometry().equals(committed) && restored.source().isOf(Blocks.STONE)
                && restored.authoredRigid() && !restored.organic(), "NBT preserves ownership, material and revision");
        c.assertTrue(!restored.submit(edit) && !restored.submit(new EditRequest(operation, committed.revision(), 1, 0))
                && !restored.submit(new EditRequest(operation + 100, before.revision(), 1, 0))
                && restored.geometry().equals(committed), "reject replay, reused operation ID and stale revision after load");
        c.assertTrue(!restored.submit(piece.address(), committed, new EditRequest(operation+101,committed.revision(),1,0)),
                "unloaded geometry generation must not accept a worker result");
        var future = saved.copy();
        future.getCompound("hyRender").putInt("schema", 99);
        future.getCompound("hyRender").putString("future", "retained");
        restored.read(future, world.getRegistryManager());
        c.assertTrue(restored.geometryReadOnly() && restored.mask() == committed.mask()
                && CreateAssembly.ownsGeometry(state) && !CreateAssembly.canTransferCut(world, p, state)
                && CreateAssembly.checkSelection(world, Map.of(p,state), p, p) == CreateAssembly.Selection.LOCKED_CUT
                && !restored.submit(new EditRequest(99,0,1,0))
                && restored.createNbt(world.getRegistryManager()).getCompound("hyRender").equals(future.getCompound("hyRender")),
                "unknown schema retains its opaque data and rejects edits");
        var legacy = saved.copy();
        legacy.remove("hyRender");
        restored.read(legacy, world.getRegistryManager());
        c.assertTrue(!restored.geometryReadOnly() && restored.geometry().revision() == 0
                && restored.mask() == committed.mask(), "Sol 28 mask migrates without changing the tunnel");
        restored.read(saved,world.getRegistryManager());
        assertSnapshot(c, p, restored);
    }

    private static void assertSnapshot(TestContext c, BlockPos pos, CarvedBlockEntity piece) {
        var view = ForgeTerrainData.at(c.getWorld(),pos);
        c.assertTrue(view != null && view.revision() == piece.geometry().revision()
                && view.mask() == piece.geometry().mask() && view.source().equals(piece.source()) && !view.organic(),
                "Forge model data must follow the authoritative rigid shape and revision");
    }

    /** The exposed end of the wall has 12 quarter-faces. The internal seam has none. */
    private static void assertRim(TestContext c, BlockPos p, int outward) {
        var world = c.getWorld();
        var mesh = new HybridMesh(HybridTerrain.snapshot(world, p, ForgeTerrainData.at(world,p)));
        double area = 0;
        for (var face : mesh.faces()) {
            if (face.direction() < 4) continue;
            c.assertTrue(face.direction() == outward, "no internal faces across the X seam");
            for (var vertex : face.vertices()) {
                c.assertTrue(vertex.position().equals(vertex.texturePosition()), "machined rim must stay on the lattice");
            }
            var a = face.vertices().get(0).position();
            var b = face.vertices().get(2).position();
            area += Math.abs((b.y()-a.y()) * (b.z()-a.z()));
        }
        c.assertTrue(area == .75, "exposed mesh area must match the 0.5 by 0.5 opening");
    }

    private static void assertPassage(TestContext c, BlockPos entry, BlockPos obstruction) {
        var world = c.getWorld();
        var from = Vec3d.ofCenter(entry).add(-1,0,0);
        var to = from.add(3,0,0);
        var sweep = new Box(from, to).expand(0,.2,.2);
        c.assertTrue(world.isSpaceEmpty(sweep) == (obstruction == null), "0.4 m probe crosses only the completed tunnel");
        c.assertTrue(!world.isSpaceEmpty(sweep.expand(0,.1,.1)), "a 0.6 m probe must still collide with the rim");
        for (var type : java.util.List.of(RaycastContext.ShapeType.COLLIDER, RaycastContext.ShapeType.OUTLINE)) {
            var hit = world.raycast(new RaycastContext(from,to,type,RaycastContext.FluidHandling.NONE,ShapeContext.absent()));
            c.assertTrue(obstruction == null ? hit.getType() == HitResult.Type.MISS
                    : hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(obstruction),
                    type + " should stop at the first uncut block");
            var rim = world.raycast(new RaycastContext(from.add(0,.375,0),to.add(0,.375,0),type,
                    RaycastContext.FluidHandling.NONE,ShapeContext.absent()));
            c.assertTrue(rim.getType() == HitResult.Type.BLOCK && rim.getBlockPos().equals(entry),
                    type + " must hit the upper strip of the first block");
        }
    }
}
