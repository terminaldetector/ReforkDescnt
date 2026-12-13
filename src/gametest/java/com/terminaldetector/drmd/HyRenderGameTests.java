package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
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
    private static final long TUNNEL = MicroGrid.build((x,y,z) -> y >= 1 && y <= 2 && z >= 1 && z <= 2);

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

    @GameTest(templateName=EMPTY_STRUCTURE, batchId="hyrender-wrench", tickLimit=200)
    public void wrenchRespectsCutsAndPrintedGuide(TestContext c) {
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
                new ItemResourceGameTests().blockBodyGuideAndControlCoreCanBeCrafted(c);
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
