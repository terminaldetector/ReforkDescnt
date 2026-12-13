package com.terminaldetector.drmd;

import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

/** Two real stone blocks on opposite sides of a chunk boundary. No client renderer required. */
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
