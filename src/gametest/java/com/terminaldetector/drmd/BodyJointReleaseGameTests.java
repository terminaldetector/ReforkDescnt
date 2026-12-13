package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointLink;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.List;
import java.util.UUID;

@GameTestPrefix("drmd.supportlossgametests")
public final class BodyJointReleaseGameTests {
    private static final BlockPos CELL = BlockPos.ORIGIN;
    private static final List<BlockBodyEntity.Cell> PANEL =
            List.of(new BlockBodyEntity.Cell(CELL, Blocks.BRICKS.getDefaultState()));

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="joint-registry-kinematics")
    public void materialBreakReleasesAtMovingAnchorOnce(TestContext c) {
        var at = Vec3d.of(c.getAbsolutePos(new BlockPos(5, 100, 5)));
        sever(c, at, true, false);
        sever(c, at, false, false);
        sever(c, at, false, true);
        System.out.println("HYRENDER_JOINT_RELEASE_PASS split=true pointVelocity=true spin=true lastCell=true noDouble=true");
        c.complete();
    }

    private static BodyJointLink link(BlockBodyEntity parent, BlockBodyEntity child) {
        return new BodyJointLink(UUID.randomUUID(),
                new BodyJointLink.Endpoint(parent.getUuid(), CELL, new Vec3(1,.375,.375), Quat.IDENTITY),
                new BodyJointLink.Endpoint(child.getUuid(), CELL, new Vec3(0,.375,.375), Quat.IDENTITY),
                BodyJointConstraint.Kind.FIXED, 0, 0, 0, 0, 10000, 10000, false);
    }

    private static void sever(TestContext c, Vec3d at, boolean split, boolean movingChild) {
        var world = c.getWorld();
        var q = new Quat(.13,.35,-.41,.85).normalized();
        var carrier = BlockBodyEntity.createLocal(world, PANEL, at, q,
                new Vec3d(3,-1,.5), new Vec3d(.2,.3,-.4));
        var child = BlockBodyEntity.createLocal(world, PANEL, carrier.localToWorld(new Vec3d(1,0,0)),
                q, Vec3d.ZERO, Vec3d.ZERO);
        var registry = BodyJointRegistry.get(world);
        var joint = link(carrier, child);
        BlockBodyEntity fragment = null;
        try {
            var contact = child.localToWorld(new Vec3d(0,.375,.375));
            var expected = carrier.surfaceVelocityAt(contact);
            var spin = carrier.physics().angularVelocity();
            if (movingChild) {
                child.physics().withLinearVelocity(new Vec3(.35,-.1,.5)).withAngularVelocity(new Vec3(.4,.2,-.2));
                expected = child.surfaceVelocityAt(contact);
                spin = child.physics().angularVelocity();
            }
            var before = child.getPos();
            registry.add(world, carrier, child, joint);
            if (split) {
                var plane = MicroGrid.build((x,y,z) -> x == 2);
                c.assertTrue(carrier.cutLocalBlock(CELL, carrier.shapeRevision(), plane), "split third quarter");
                var migrated = registry.find(joint.id()).orElseThrow();
                fragment = BodySpatialIndex.find(world, migrated.a().body()).orElseThrow();
                c.assertTrue(fragment != carrier && carrier.localCut(CELL) != null && fragment.localCut(CELL) != null,
                        "the remaining quarter owns the bolt even though both cells are still occupied");
                c.assertTrue(fragment.cutLocalBlock(CELL, fragment.shapeRevision(), MicroGrid.set(0L,3,1,1)),
                        "remove only the quarter-cell under the bolt");
                c.assertTrue(!fragment.getLocalBlock(CELL).isAir(), "the backing is still partially occupied");
                boolean rejected = false;
                try { registry.add(world, fragment, child, link(fragment, child)); }
                catch (IllegalArgumentException expectedHole) { rejected = true; }
                c.assertTrue(rejected, "a new joint cannot bind empty air in a partial block");
            } else {
                c.assertTrue(carrier.setLocalBlock(CELL, Blocks.AIR.getDefaultState()) && carrier.isRemoved(),
                        "remove the final carrier block through the same edit path");
            }
            c.assertTrue(registry.find(joint.id()).isEmpty() && !registry.containsBody(child.getUuid()),
                    "a severed joint cannot suppress contacts or drive the released component");
            c.assertTrue(!child.isRemoved() && child.getPos().equals(before)
                    && child.surfaceVelocityAt(contact).squaredDistanceTo(expected) < 1e-12
                    && child.physics().angularVelocity().minus(spin).lengthSquared() < 1e-12,
                    "the physical child keeps its contact velocity, pose and spin exactly once");
        } finally {
            if (fragment != null && fragment != carrier) fragment.discard();
            if (!carrier.isRemoved()) carrier.discard();
            child.discard();
        }
    }
}
