package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCycle;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointLink;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.mechanism.BodyMountedWeapons;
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

/** The intact station's engineering gallery. Local edits and the weld use existing BlockBody persistence. */
final class OrbitalStationEngineering {
    static final BlockPos OFFSET = new BlockPos(0, 8, -3);
    static final BlockPos DOCK_MAST = OFFSET.down(), SECTION_MOUNT = BlockPos.ORIGIN;
    static final BlockPos POWER_CELL = new BlockPos(-2, 20, -1), POWER_SWITCH = POWER_CELL.up();
    static final BlockPos HATCH = new BlockPos(1, 20, 0);
    static final int TOP_DECK = 40;
    static final BlockPos TOP_SOCKET = new BlockPos(3, TOP_DECK + 2, -3);
    private static final Vec3 ARTIFICIAL_DOWN = new Vec3(0, -4, 0), ZERO = new Vec3(0, 0, 0);

    private OrbitalStationEngineering() {}

    static UUID sectionId(UUID dock) { return named(dock, "engineering"); }
    static UUID weldId(UUID dock) { return named(dock, "engineering-weld"); }
    private static UUID named(UUID dock, String role) {
        return UUID.nameUUIDFromBytes((dock + "/" + role).getBytes(StandardCharsets.UTF_8));
    }

    static Box spawnBounds(AsteroidOrbitRecord.Pose pose) {
        var local = new com.terminaldetector.drmd.physics.collision.BodyBounds(new Vec3(-4, 0, -6), new Vec3(5, 51, 6));
        var origin = pose.centre();
        var box = com.terminaldetector.drmd.physics.collision.OrientedBox.local(local, new Vec3(origin.x, origin.y, origin.z),
                ZERO, pose.rotation()).bounds();
        return new Box(box.min().x(), box.min().y(), box.min().z(), box.max().x(), box.max().y(), box.max().z()).expand(1.5);
    }

    static List<BlockBodyEntity.Cell> cells() {
        var grid = new LinkedHashMap<BlockPos, BlockState>();
        for (int deck : new int[]{0, 20, TOP_DECK}) {
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 3; z++) {
                    if (x >= 1 && x <= 2 && z >= 0 && z <= 1) continue; // continuous 2×2 flight shaft
                    grid.put(new BlockPos(x, deck, z), Blocks.OXIDIZED_COPPER.getDefaultState());
                }
            }
        }
        // Three spars leave open entry from the rear and an external route between the decks.
        for (int y = 1; y <= TOP_DECK; y++) {
            for (int x : new int[]{-3, 3}) {
                grid.put(new BlockPos(x, y, -3), (y % 10 == 0 ? Blocks.SEA_LANTERN : Blocks.IRON_BLOCK).getDefaultState());
            }
            grid.put(new BlockPos(-3, y, 3), Blocks.PRISMARINE_BRICKS.getDefaultState());
        }
        for (int x = -3; x <= 0; x++) {
            for (int y = TOP_DECK + 1; y <= TOP_DECK + 2; y++) {
                grid.put(new BlockPos(x, y, -3), Blocks.CYAN_STAINED_GLASS.getDefaultState());
            }
        }
        grid.put(TOP_SOCKET.down(), Blocks.IRON_BLOCK.getDefaultState());
        grid.put(TOP_SOCKET, Blocks.IRON_BLOCK.getDefaultState());
        grid.put(HATCH, Blocks.OAK_TRAPDOOR.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.WEST));
        grid.put(POWER_CELL, ReactorCoreBlock.withCycle(ModWorldBlocks.REACTOR_CORE.getDefaultState(),
                ReactorCycle.stable(ReactorCycle.SHIP)));
        for (var direction : Direction.Type.HORIZONTAL)
            grid.put(POWER_CELL.offset(direction),ModWorldBlocks.REACTOR_COIL.getDefaultState());
        grid.put(POWER_CELL.down(),ModWorldBlocks.REACTOR_STABILIZER.getDefaultState());
        grid.put(POWER_SWITCH, Blocks.LEVER.getDefaultState().with(Properties.BLOCK_FACE, BlockFace.FLOOR).with(Properties.POWERED, true));
        return grid.entrySet().stream().map(e -> new BlockBodyEntity.Cell(e.getKey(), e.getValue())).toList();
    }

    static boolean powered(BlockBodyEntity section) {
        var lever = section.getLocalBlock(POWER_SWITCH);
        var core=section.getLocalBlock(POWER_CELL);
        return (core.isOf(ModWorldBlocks.UNSTABLE_REACTOR)
                || ReactorCoreBlock.powered(core) && core.get(ReactorCoreBlock.STAGE)>=ReactorCycle.SHIP)
                && lever.isOf(Blocks.LEVER) && lever.get(Properties.POWERED)
                && BodyMountedWeapons.support(POWER_SWITCH, lever).equals(POWER_CELL);
    }

    static void updateGravity(BlockBodyEntity section) {
        Vec3 gravity = powered(section) ? ARTIFICIAL_DOWN : ZERO;
        if (!gravity.equals(section.passengerGravity())) section.setPassengerGravity(gravity);
    }

    static BlockBodyEntity attach(ServerWorld world, BlockBodyEntity dock) {
        var id = dock.getUuid();
        var origin = dock.localToWorld(Vec3d.of(OFFSET));
        var spin = dock.physics().angularVelocity();
        var section = BlockBodyEntity.createLocal(world, cells(), origin, dock.rotation(), dock.surfaceVelocityAt(origin),
                new Vec3d(spin.x(), spin.y(), spin.z()), sectionId(id));
        try {
            var a = new BodyJointLink.Endpoint(id, DOCK_MAST, new Vec3(.5, 8, -2.5), Quat.IDENTITY);
            var b = new BodyJointLink.Endpoint(section.getUuid(), SECTION_MOUNT, new Vec3(.5, 0, .5), Quat.IDENTITY);
            var link = new BodyJointLink(weldId(id), a, b, BodyJointConstraint.Kind.FIXED,
                    0, 0, 0, 0, 80_000, 80_000, false);
            BodyJointRegistry.get(world).add(world, dock, section, link);
            updateGravity(section);
        } catch (RuntimeException failure) {
            section.discard();
            throw failure;
        }
        return section;
    }
}
