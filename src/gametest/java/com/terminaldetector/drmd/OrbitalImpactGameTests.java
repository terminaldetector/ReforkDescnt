package com.terminaldetector.drmd;

import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.MicroStore;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;

public final class OrbitalImpactGameTests implements FabricGameTest {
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

            slow.tick();
            unattended.tick();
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
