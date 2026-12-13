package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.flight.GrappleAnchor;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;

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
            verifyMoving(c, player, target.up(3));
            System.out.println("HYRENDER_GRIP_PASS firstCut=true revision=true contactLost=true ownerReplaced=true");
        } finally {
            player.discard();
            world.setBlockState(target, Blocks.AIR.getDefaultState(), 2);
            world.setBlockState(target.down(), Blocks.AIR.getDefaultState(), 2);
        }
    }

    private static void verifyMoving(TestContext c, ServerPlayerEntity player, BlockPos origin) {
        var world = c.getWorld();
        var local = BlockPos.ORIGIN;
        var backing = origin.east(2);
        var occluder = origin.west(2);
        var hull = BlockBodyEntity.createLocal(world, List.of(new BlockBodyEntity.Cell(local,
                Blocks.BRICKS.getDefaultState())), Vec3d.of(origin));
        try {
            var eye = Vec3d.of(origin).add(-3, .375, .375);
            var aim = new Vec3d(1, 0, 0);
            player.setPosition(eye.subtract(player.getEyePos().subtract(player.getPos())));
            world.setBlockState(backing, Blocks.IRON_BLOCK.getDefaultState(), 2);
            world.setBlockState(occluder, Blocks.IRON_BLOCK.getDefaultState(), 2);
            var wall = GrappleAnchor.acquire(player, aim, 3);
            c.assertTrue(wall != null && wall.mount() == null && wall.block().equals(occluder),
                    "the hook cannot see a hull through terrain");
            world.setBlockState(occluder, Blocks.AIR.getDefaultState(), 2);
            var grip = GrappleAnchor.acquire(player, aim, 3);
            c.assertTrue(grip != null && grip.mount() != null && grip.mount().body().equals(hull.getUuid())
                    && grip.material() == Blocks.BRICKS && grip.block().equals(local)
                    && grip.face() == Direction.WEST && !grip.supported(player, 4),
                    "a nearer hull owns the contact in its local frame");
            c.assertTrue(hull.cutLocalBlock(local, grip.revision(), MicroGrid.set(0L, 3, 3, 3)),
                    "remove corner away from grip");
            var chipped = grip.refresh(player, 3);
            c.assertTrue(chipped != null && chipped.revision() > grip.revision()
                    && chipped.point().squaredDistanceTo(grip.point()) < 1e-12, "track surviving material after COM change");
            var orientation = new Quat(.12, .35, .28, .81).normalized();
            c.assertTrue(hull.resolveContactPose(hull.massPosition().plus(new Vec3(0,.3,.2)), orientation),
                    "translate and rotate the gripped hull");
            var turned = chipped.refresh(player, 3);
            var outward = orientation.rotate(new Vec3(-1,0,0));
            c.assertTrue(turned != null && turned.normal().squaredDistanceTo(
                    new Vec3d(outward.x(), outward.y(), outward.z())) < 1e-12
                    && turned.point().squaredDistanceTo(hull.localToWorld(grip.localPoint())) < 1e-12
                    && turned.point().squaredDistanceTo(grip.point()) > .001,
                    "translation and rotation update both grip and normal before pull");
            c.assertTrue(hull.cutLocalBlock(local, turned.revision(), MicroGrid.set(0L, 0, 1, 1))
                    && !turned.supported(player, 3), "a lost material patch releases rather than rebinding deeper");
            var contact = hull.localToWorld(new Vec3d(.25,.375,.375));
            var outside = hull.localToWorld(new Vec3d(-2,.375,.375));
            player.setPosition(outside.subtract(player.getEyePos().subtract(player.getPos())));
            var recessed = GrappleAnchor.acquire(player, contact.subtract(outside), 3);
            c.assertTrue(recessed != null && recessed.mount() != null
                    && Math.abs(recessed.localPoint().x - .25) < 1e-6, "ray reaches the rotated recess");
            hull.discard();
            c.assertTrue(!recessed.supported(player, 3), "a removed body cannot pull the player");
            System.out.println("HYRENDER_MOVING_GRIP_PASS occlusion=true rotation=true release=true recess=true");
        } finally {
            if (!hull.isRemoved()) hull.discard();
            world.setBlockState(occluder, Blocks.AIR.getDefaultState(), 2);
            world.setBlockState(backing, Blocks.AIR.getDefaultState(), 2);
        }
    }
}
