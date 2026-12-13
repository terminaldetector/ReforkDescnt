package com.terminaldetector.drmd;

import com.terminaldetector.drmd.flight.GrappleAnchor;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.Blocks;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Run in the loaded material fixture, away from the structure template's barrier. */
final class GrappleAnchorChecks {
    private GrappleAnchorChecks() {}

    static void verify(TestContext c, BlockPos target) {
        var world = c.getWorld();
        var stone = OrganicMaterials.rigid(Blocks.STONE.getDefaultState());
        var player = c.createMockCreativeServerPlayerInWorld();
        try {
            world.setBlockState(target.down(), Blocks.BEDROCK.getDefaultState(), 2);
            world.setBlockState(target, stone, 2);
            var eye = Vec3d.of(target).add(-3, .375, .375);
            player.setPosition(eye.subtract(player.getEyePos().subtract(player.getPos())));
            var aim = new Vec3d(1, 0, 0);
            var start = GrappleAnchor.acquire(player, aim, 3);
            c.assertTrue(start != null && start.block().equals(target) && start.face() == Direction.WEST
                    && start.material() == Blocks.STONE && !start.supported(player, 4),
                    "grip uses original stone and belongs to its current portal frame");
            world.setBlockState(target, Blocks.IRON_BLOCK.getDefaultState(), 2);
            c.assertTrue(!start.supported(player, 3), "same collider made of another material releases the grip");
            world.setBlockState(target, stone, 2);
            start = GrappleAnchor.acquire(player, aim, 3);
            c.assertTrue(start != null, "the new stone accepts a fresh grip");
            var piece = CarvedBlock.replace(world, target, stone, MicroGrid.clear(MicroGrid.FULL, 3, 3, 3));
            var grip = start.refresh(player, 3);
            c.assertTrue(piece != null && grip != null && grip.owner().equals(piece.address())
                    && grip.revision() == piece.geometry().revision() && grip.point().equals(start.point()),
                    "first cut outside the contact transfers the grip to the partial cell");
            piece.setMask(MicroGrid.clear(piece.mask(), 3, 3, 2));
            var next = grip.refresh(player, 3);
            c.assertTrue(next != null && next.revision() > grip.revision() && next.refresh(player, 3) == next,
                    "surviving contact tracks the latest revision and is reusable without edits");

            piece.setMask(MicroGrid.clear(piece.mask(), 0, 1, 1));
            c.assertTrue(!next.supported(player, 3), "the hook cannot jump to newly exposed material");
            var inner = GrappleAnchor.acquire(player, aim, 3);
            c.assertTrue(inner != null && Math.abs(inner.localPoint().x - .25) < 1e-6,
                    "a new grip can land on the recessed face");
            var saved = piece.createNbt(world.getRegistryManager());
            world.setBlockState(target, stone, 2);
            var replacement = CarvedBlock.replace(world, target, stone, piece.mask());
            c.assertTrue(replacement != null && replacement != piece, "restored cell has a fresh owner");
            replacement.read(saved, world.getRegistryManager());
            c.assertTrue(replacement.geometry().equals(piece.geometry()) && !inner.supported(player, 3),
                    "rebuilding the same surface does not resurrect a grip on the removed owner");
            System.out.println("HYRENDER_GRIP_PASS firstCut=true revision=true contactLost=true ownerReplaced=true");
        } finally {
            player.discard();
            world.setBlockState(target, Blocks.AIR.getDefaultState(), 2);
            world.setBlockState(target.down(), Blocks.AIR.getDefaultState(), 2);
        }
    }
}
