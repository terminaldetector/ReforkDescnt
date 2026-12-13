package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointLink;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Station-local sections above the existing docking and engineering decks. A page is one real mutable grid. */
final class OrbitalStationPage {
    static final int COUNT = 13, HEIGHT = 700, FIRST_Y = 51, STRIDE = 50;
    static final BlockPos BOTTOM_SOCKET = new BlockPos(3, 0, -3);
    static boolean isPage(int member) { return member > BeltArcMember.COUNT && member <= BeltArcMember.COUNT + COUNT; }
    static int number(int member) { return member - BeltArcMember.COUNT; }
    static int baseY(int page) { return FIRST_Y + (page - 1) * STRIDE; }
    static int height(int page) { return Math.min(STRIDE, HEIGHT - baseY(page)); }
    static BlockPos offset(int page) { return new BlockPos(0, baseY(page), -3); }
    static BlockPos roofSocket(int page) { return new BlockPos(3, height(page) - 1, -3); }
    static UUID weldId(UUID station, int page) {
        return UUID.nameUUIDFromBytes((station + "/station-weld/" + page).getBytes(StandardCharsets.UTF_8));
    }

    static AsteroidOrbitRecord.Pose atOffset(AsteroidOrbitRecord.Pose base, BlockPos offset) {
        var local = base.rotation().rotate(new Vec3(offset.getX(), offset.getY(), offset.getZ()));
        var delta = new Vec3d(local.x(), local.y(), local.z());
        return new AsteroidOrbitRecord.Pose(base.centre().add(delta), base.rotation(),
                base.velocity().add(base.angularVelocity().crossProduct(delta)), base.angularVelocity());
    }

    static Box bounds(AsteroidOrbitRecord.Pose pose, int page) {
        var local = new BodyBounds(new Vec3(-6, 0, -4), new Vec3(7, height(page), 5));
        var origin = pose.centre();
        var box = OrientedBox.local(local, new Vec3(origin.x, origin.y, origin.z), new Vec3(0, 0, 0), pose.rotation()).bounds();
        return new Box(box.min().x(), box.min().y(), box.min().z(), box.max().x(), box.max().y(), box.max().z()).expand(1.5);
    }

    /** Repeated decks share a palette; the shorter, armed crown has its own layout. */
    static int geometryPage(int page) {
        return page == COUNT || page == CitadelMount.PAGE ? page : 1 + (page - 1) % 3;
    }

    static List<BlockBodyEntity.Cell> cells(int page) {
        page = geometryPage(page);
        var grid = new LinkedHashMap<BlockPos, BlockState>();
        int last = height(page) - 1;
        int width = page % 3 == 2 ? 6 : 4;
        for (int y = 0; y <= last; y++) {
            for (int x : new int[]{-3, 3}) {
                grid.put(new BlockPos(x, y, -3), (y % 12 == 5 ? Blocks.SEA_LANTERN : Blocks.IRON_BLOCK).getDefaultState());
            }
            if (page % 3 == 0) grid.put(new BlockPos(-3, y, 3), Blocks.PRISMARINE_BRICKS.getDefaultState());
            if (y != 0 && y != last && y != 21) continue;
            for (int x = -width; x <= width; x++) {
                for (int z = -3; z <= 3; z++) {
                    if (x >= 1 && x <= 2 && z >= 0 && z <= 1) continue;
                    grid.put(new BlockPos(x, y, z), Blocks.OXIDIZED_COPPER.getDefaultState());
                }
            }
        }
        // Open loading galleries alternate with shielded observation bridges and enclosed service bays.
        for (int x = -width; x <= width; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean rear = z == -3;
                boolean side = Math.abs(x) == width;
                if (!rear && !side) continue;
                if(page==CitadelMount.PAGE && (rear&&Math.abs(x)<=1 || side&&Math.abs(z)<=1))continue;
                if (page % 3 == 2 && !rear) continue;
                for (int y = 22; y <= 24; y++) {
                    grid.put(new BlockPos(x, y, z), (page % 3 == 1 && y > 22 ? Blocks.CYAN_STAINED_GLASS : Blocks.PRISMARINE_BRICKS).getDefaultState());
                }
            }
        }
        grid.put(new BlockPos(1, 21, 0), Blocks.OAK_TRAPDOOR.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.WEST));
        grid.put(new BlockPos(-2, 22, -2), (page % 3 == 2 ? Blocks.GOLD_BLOCK : Blocks.SEA_LANTERN).getDefaultState());
        if (page == COUNT) {
            var gun = new BlockPos(0, last, 0);
            grid.put(gun, ModWorldBlocks.SHIP_LASER.getDefaultState().with(Properties.FACING, Direction.UP));
            grid.put(gun.north(), Blocks.LEVER.getDefaultState().with(Properties.BLOCK_FACE, BlockFace.WALL)
                    .with(Properties.HORIZONTAL_FACING, Direction.NORTH));
        }
        return grid.entrySet().stream().map(e -> new BlockBodyEntity.Cell(e.getKey(), e.getValue())).toList();
    }

    static boolean dockingFacesMeet(BlockBodyEntity lower, BlockPos socket, BlockBodyEntity upper) {
        if (lower.getLocalBlock(socket).isAir() || upper.getLocalBlock(BOTTOM_SOCKET).isAir()) return false;
        Vec3d left = lower.localToWorld(Vec3d.ofCenter(socket).add(0, .5, 0));
        Vec3d right = upper.localToWorld(Vec3d.ofCenter(BOTTOM_SOCKET).subtract(0, .5, 0));
        var a = lower.rotation(); var b = upper.rotation();
        double alignment = Math.abs(a.x()*b.x() + a.y()*b.y() + a.z()*b.z() + a.w()*b.w());
        return alignment > .999 && left.squaredDistanceTo(right) < .04
                && lower.surfaceVelocityAt(left).squaredDistanceTo(upper.surfaceVelocityAt(right)) < .25;
    }

    static void weld(ServerWorld world, UUID id, BlockBodyEntity lower, BlockPos socket, BlockBodyEntity upper) {
        var a = new BodyJointLink.Endpoint(lower.getUuid(), socket, new Vec3(socket.getX()+.5, socket.getY()+1, socket.getZ()+.5), Quat.IDENTITY);
        var b = new BodyJointLink.Endpoint(upper.getUuid(), BOTTOM_SOCKET, new Vec3(3.5, 0, -2.5), Quat.IDENTITY);
        BodyJointRegistry.get(world).add(world, lower, upper, new BodyJointLink(id, a, b, BodyJointConstraint.Kind.FIXED,
                0, 0, 0, 0, 80_000, 80_000, false));
    }
}
