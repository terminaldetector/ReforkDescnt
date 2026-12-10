package com.terminaldetector.drmd;

import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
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

    private static BlockBodyEntity bodyAbove(ServerWorld world, BlockPos block, double downSpeed) {
        var cells = List.of(new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.IRON_BLOCK.getDefaultState()));
        return BlockBodyEntity.createOrbitalConstruction(world, cells, Vec3d.of(block).add(0, .8, 0),
                new Vec3d(0, -downSpeed, 0), Vec3d.ZERO);
    }
}
