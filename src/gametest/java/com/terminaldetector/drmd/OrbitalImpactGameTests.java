package com.terminaldetector.drmd;

import com.terminaldetector.drmd.network.TerrainImpactSync;
import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.MicroStore;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;

@GameTestPrefix("drmd.orbitalimpactgametests")
public final class OrbitalImpactGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-impact")
    public void anIncomingOrbitalBodyCarvesItsActualContactOnce(TestContext ctx) {
        var world = ctx.getWorld();
        var profile = PhysicsProfileState.get(world);
        var previousProfile = profile.profile();
        var player = ctx.createMockCreativeServerPlayerInWorld();
        var ground = ctx.getAbsolutePos(new BlockPos(2, 5, 2));
        var slowGround = ground.east(3);
        var unattendedGround = ground.east(6);
        for (var pos : List.of(ground, slowGround, unattendedGround)) {
            world.setBlockState(pos, Blocks.STONE.getDefaultState());
        }
        player.setPosition(Vec3d.ofCenter(ground.south(4)));
        var fast = bodyAbove(world, ground, 18);
        var slow = bodyAbove(world, slowGround, 2);
        var unattended = bodyAbove(world, unattendedGround, 18);
        try {
            profile.set(PhysicsProfile.EXPANDED);
            fast.attributeOrbitalImpact(player);
            slow.attributeOrbitalImpact(player);

            fast.tick();
            ctx.assertTrue(world.getBlockEntity(ground) instanceof CarvedBlockEntity carved
                            && carved.source().isOf(Blocks.STONE) && carved.mask() != MicroGrid.FULL,
                    "the swept contact removes part of the actual stone block");
            var contact = (CarvedBlockEntity) world.getBlockEntity(ground);
            long firstMask = contact.mask();
            fast.tick();
            ctx.assertTrue(contact.mask() == firstMask, "resting over the same contact does not repeat the edit");

            var recorded = WorldEventState.get(world).recentImpacts();
            slow.tick();
            unattended.tick();
            ctx.assertTrue(WorldEventState.get(world).recentImpacts().equals(recorded),
                    "slow and unattributed bodies cannot publish a terrain edit");
            ctx.assertTrue(world.getBlockState(slowGround).isOf(Blocks.STONE),
                    "slow contact cannot carve the surface");
            ctx.assertTrue(world.getBlockState(unattendedGround).isOf(Blocks.STONE),
                    "an unattributed body still collides without editing the world");
        } finally {
            profile.set(previousProfile);
            fast.discard();
            slow.discard();
            unattended.discard();
            player.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-surface-stroke")
    public void grazingContactCutsOneConnectedSurfaceAndStopsAtAGap(TestContext ctx) {
        var world = ctx.getWorld();
        var profile = PhysicsProfileState.get(world);
        var previousProfile = profile.profile();
        var player = ctx.createMockCreativeServerPlayerInWorld();
        var first = ctx.getAbsolutePos(new BlockPos(2, 5, 2));
        var interrupted = first.south(4);
        for (var start : List.of(first, interrupted)) {
            for (int x = -1; x <= 3; x++) world.setBlockState(start.east(x), Blocks.STONE.getDefaultState());
        }
        world.setBlockState(interrupted.east(), Blocks.AIR.getDefaultState());
        player.setPosition(Vec3d.ofCenter(first.west(4)));
        var area = new Box(first).expand(8);
        var dropsBefore = world.getEntitiesByClass(ItemEntity.class, area, ItemEntity::isAlive).size();
        var intactRun = grazingBody(world, first);
        var gapRun = grazingBody(world, interrupted);
        try {
            profile.set(PhysicsProfile.EXPANDED);
            intactRun.attributeOrbitalImpact(player);
            gapRun.attributeOrbitalImpact(player);
            intactRun.tick();
            gapRun.tick();

            var left = (CarvedBlockEntity)world.getBlockEntity(first);
            var right = (CarvedBlockEntity)world.getBlockEntity(first.east());
            ctx.assertTrue(left != null && right != null, "one resolved oblique contact deforms both stones");
            boolean joined = false;
            for (int y = 0; y < MicroGrid.EDGE; y++) for (int z = 0; z < MicroGrid.EDGE; z++) {
                if (!MicroGrid.get(left.mask(), 3, y, z) && !MicroGrid.get(right.mask(), 0, y, z)) joined = true;
            }
            ctx.assertTrue(joined, "missing cells on the common face join the groove");
            ctx.assertTrue(world.getBlockState(first.west()).isOf(Blocks.STONE)
                            && world.getBlockState(first.east(3)).isOf(Blocks.STONE),
                    "the terrain behind the impact and beyond its reach stays solid");
            ctx.assertTrue(world.getBlockEntity(interrupted) instanceof CarvedBlockEntity
                            && world.getBlockState(interrupted.east(2)).isOf(Blocks.STONE),
                    "a real air gap ends the deformation before the next stone");
            for (var piece : List.of(left, right)) {
                var saved = piece.createNbt(world.getRegistryManager());
                var restored = new CarvedBlockEntity(piece.getPos(), piece.getCachedState());
                restored.read(saved, world.getRegistryManager());
                ctx.assertTrue(restored.mask() == piece.mask() && restored.source().isOf(Blocks.STONE)
                                && MicroStore.get(world).mask(piece.getPos()) == restored.mask(),
                        "each edited block serializes its exact terrain mask and source");
            }
            var ledger = WorldEventState.get(world);
            var events = ledger.recentImpacts();
            var connected = events.get(events.size() - 2);
            var stopped = events.getLast();
            ctx.assertTrue(connected.body().equals(intactRun.getUuid()) && connected.tick() == world.getTime()
                            && connected.bodyRevision() == intactRun.shapeRevision()
                            && connected.changed().getFirst().equals(first) && connected.changed().contains(first.east())
                            && !connected.changed().contains(first.east(3))
                            && stopped.id() > connected.id() && stopped.body().equals(gapRun.getUuid())
                            && stopped.changed().equals(List.of(interrupted)),
                    "one stable event per impact identifies its body, tick, and only the actual edits");
            var copy = WorldEventState.fromNbt(ledger.writeNbt(new NbtCompound(), world.getRegistryManager()),
                    world.getRegistryManager());
            ctx.assertTrue(copy.recentImpacts().equals(events), "world history restores both edits under the same event IDs");
            var markers = TerrainImpactSync.snapshot(world).markers();
            ctx.assertTrue(markers.getLast().id() == stopped.id() && markers.getLast().contact().equals(interrupted)
                            && markers.get(markers.size() - 2).contact().equals(first),
                    "reconnecting map receives the same committed impact coordinates and event IDs");
            ctx.assertTrue(world.getEntitiesByClass(ItemEntity.class, area, ItemEntity::isAlive).size() == dropsBefore,
                    "the groove creates no dropped item entities");
        } finally {
            profile.set(previousProfile);
            intactRun.discard();
            gapRun.discard();
            player.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "orbital-fragment")
    public void aMovingRodKeepsItsAncestryAndMaterialVelocityAcrossTwoCuts(TestContext ctx) {
        var world = ctx.getWorld();
        var cells = new java.util.ArrayList<BlockBodyEntity.Cell>();
        for (int x = 0; x < 7; x++) cells.add(new BlockBodyEntity.Cell(new BlockPos(x, 0, 0), Blocks.IRON_BLOCK.getDefaultState()));
        var spin = new Vec3d(0, .35, .15);
        var original = BlockBodyEntity.createOrbitalConstruction(world, cells,
                Vec3d.of(ctx.getAbsolutePos(new BlockPos(2, 6, 2))), new Vec3d(6, -2, 4), spin);
        var root = original.getUuid();
        var endpoint = original.localToWorld(new Vec3d(6.5, .5, .5));
        var velocity = original.surfaceVelocityAt(endpoint);
        var recovered = new BlockBodyEntity(ModEntities.BLOCK_BODY, world);
        try {
            var cut = new BlockPos(3, 0, 0);
            ctx.assertTrue(original.setLocalBlock(cut, Blocks.AIR.getDefaultState()), "cut the real connecting material");
            var child = BodySpatialIndex.loaded(world).stream().filter(body -> body.orbitalParent() != null
                    && body.orbitalParent().parent().equals(root)).findFirst().orElseThrow();
            ctx.assertTrue(original.cells().size() == 3 && child.cells().size() == 3
                            && child.orbitalConstructionId().equals(root) && child.orbitalParent().parentRevision() == 0,
                    "the surviving six cells are divided once under the original identity");
            ctx.assertTrue(child.setLocalBlock(new BlockPos(5, 0, 0), Blocks.AIR.getDefaultState()),
                    "cut the actual moving component a second time");
            var pieces = BodySpatialIndex.loaded(world).stream().filter(body -> body.orbitalConstructionId().equals(root)).toList();
            var end = pieces.stream().filter(body -> body.orbitalParent() != null
                    && body.orbitalParent().parent().equals(child.getUuid())).findFirst().orElseThrow();
            ctx.assertTrue(pieces.size() == 3 && end.cells().size() == 1
                            && end.localToWorld(new Vec3d(6.5, .5, .5)).squaredDistanceTo(endpoint) < 1e-12
                            && end.surfaceVelocityAt(endpoint).squaredDistanceTo(velocity) < 1e-12
                            && end.physicsAngularVelocity().squaredDistanceTo(spin) < 1e-12,
                    "detached material retains its world pose and point velocity through two mass rebases");
            ctx.assertTrue(!original.setLocalBlock(cut, Blocks.AIR.getDefaultState())
                            && !child.setLocalBlock(new BlockPos(5, 0, 0), Blocks.AIR.getDefaultState())
                            && BodySpatialIndex.loaded(world).stream().filter(body -> body.orbitalConstructionId().equals(root)).count() == 3,
                    "repeating either committed cut creates no duplicate fragment");
            recovered.readNbt(end.writeNbt(new NbtCompound()));
            ctx.assertTrue(recovered.getUuid().equals(end.getUuid()) && recovered.orbitalConstructionId().equals(root)
                            && recovered.orbitalParent().equals(end.orbitalParent())
                            && recovered.physicsVelocity().squaredDistanceTo(end.physicsVelocity()) < 1e-12
                            && recovered.physicsAngularVelocity().squaredDistanceTo(spin) < 1e-12,
                    "reloading preserves the same child identity, both ancestry links and motion");
        } finally {
            recovered.discard();
            BodySpatialIndex.loaded(world).stream().filter(body -> body.orbitalConstructionId().equals(root))
                    .forEach(BlockBodyEntity::discard);
        }
        ctx.complete();
    }

    private static BlockBodyEntity grazingBody(ServerWorld world, BlockPos start) {
        var cells = List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.IRON_BLOCK.getDefaultState()));
        return BlockBodyEntity.createOrbitalConstruction(world, cells, Vec3d.of(start).add(-.25, 1.02, 0),
                new Vec3d(40, -18, 0), Vec3d.ZERO);
    }

    private static BlockBodyEntity bodyAbove(ServerWorld world, BlockPos block, double downSpeed) {
        var cells = List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.IRON_BLOCK.getDefaultState()));
        return BlockBodyEntity.createOrbitalConstruction(world, cells, Vec3d.of(block).add(0, .8, 0),
                new Vec3d(0, -downSpeed, 0), Vec3d.ZERO);
    }
}
