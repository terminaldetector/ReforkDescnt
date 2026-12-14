package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/** Reachable pieces of once continuous orbital galleries. Their open cross-sections survive admission to BlockBody. */
public final class BeltArcMember {
    public static final int COUNT = 6;
    private static final double[] ANGLES = {-.43, -.31, -.12, .09, .24, .38};
    private static final int[] LENGTHS = {84, 55, 96, 76, 62, 89};
    private static final int START_Z = -28;

    private BeltArcMember() {}

    public static int geometryVariant(OrbitalBeltSector sector, int member) {
        if (member < 1 || member > COUNT) throw new IllegalArgumentException("Invalid belt fragment");
        return (member - 1 + sector.ordinal()) % COUNT;
    }

    /** The grid origin follows the same tilted plane at a fixed angular separation from its sector's dock. */
    public static AsteroidOrbitRecord.Pose pose(OrbitalBeltSector sector, AsteroidOrbitRecord.Pose nodePose, int member) {
        int design = geometryVariant(sector, member);
        var fragment=CitadelFragment.find(sector,member);
        double offset = fragment!=null ? fragment.phase : ANGLES[member - 1] + .013 * (design - 2);
        double cos = Math.cos(offset), sin = Math.sin(offset);
        double rate = OrbitalBeltSector.RATE;
        var centre = new Vec3d(0, OrbitalBeltSector.BASE_Y, 0);
        var radial = nodePose.centre().subtract(centre);
        var tangent = nodePose.velocity().multiply(1 / rate);
        var origin = centre.add(radial.multiply(cos)).add(tangent.multiply(sin));
        var velocity = nodePose.velocity().multiply(cos).subtract(radial.multiply(rate * sin));
        var q = nodePose.rotation();
        double s = Math.sin(-offset * .5), c = Math.cos(offset * .5);
        var rotation = new Quat(0, q.y() * c + q.w() * s, 0, q.w() * c - q.y() * s);
        return new AsteroidOrbitRecord.Pose(origin, rotation, velocity, nodePose.angularVelocity());
    }

    public static Box occupiedBounds(OrbitalBeltSector sector, int member, AsteroidOrbitRecord.Pose pose) {
        int variant = geometryVariant(sector, member);
        var local = CitadelFragment.find(sector,member)!=null ? CitadelFragment.BOUNDS : new BodyBounds(new Vec3(-6, 0, START_Z), new Vec3(7, 11, START_Z + LENGTHS[variant]));
        Vec3d p = pose.centre();
        var box = OrientedBox.local(local, new Vec3(p.x, p.y, p.z), new Vec3(0, 0, 0), pose.rotation()).bounds();
        // Swept motion over an orbital tick is under half a block.
        return new Box(box.min().x(), box.min().y(), box.min().z(), box.max().x(), box.max().y(), box.max().z()).expand(1.5);
    }

    public static List<BlockBodyEntity.Cell> geometry(OrbitalBeltSector sector, int member) {
        int variant = geometryVariant(sector, member);
        var fragment=CitadelFragment.find(sector,member);
        if(fragment!=null)return fragment.cells();
        int length = LENGTHS[variant];
        var cells = new ArrayList<BlockBodyEntity.Cell>();
        for (int step = 0; step < length; step++) {
            int z = START_Z + step;
            int rib = Math.floorMod(step + variant, 12);
            boolean cross = rib <= 1;
            // Each gallery has a continuous keel, damaged end panels, an open aisle and transverse supports.
            for (int x = -6; x <= 6; x++) {
                int fringe = Math.abs(x);
                boolean torn = step < fringe * (1 + variant % 2) || length - 1 - step < (6 + x) / 2;
                if (Math.abs(x) <= 1 || (!torn && (cross || fringe >= 4))) {
                    var deck = fringe == 6 ? Blocks.DARK_PRISMARINE : Blocks.OXIDIZED_COPPER;
                    cells.add(new BlockBodyEntity.Cell(new BlockPos(x, 0, z), deck.getDefaultState()));
                }
                if (fringe != 5 || torn) continue;
                int height = x < 0 && (variant & 1) != 0 ? 5 : 10;
                int braceTop = 1 + Math.min(rib, 12 - rib);
                for (int y = 1; y <= height; y++) {
                    if (!cross && y != height && (y < braceTop - 1 || y > braceTop)) continue;
                    var material = y == height && rib < 4 ? Blocks.SEA_LANTERN : Blocks.PRISMARINE_BRICKS;
                    cells.add(new BlockBodyEntity.Cell(new BlockPos(x, y, z), material.getDefaultState()));
                }
            }
        }
        return List.copyOf(cells);
    }
}
