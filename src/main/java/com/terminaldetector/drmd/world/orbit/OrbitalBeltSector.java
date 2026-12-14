package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.BabelComplex;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** The boarding module of each belt sector. After approach its pose and damage belong to BlockBody. */
public enum OrbitalBeltSector {
    LASER_DOCK("laser_dock", 0.0, BabelComplex.ORBIT_NODE),
    BROKEN_SPINDLE("broken_spindle", 1.17, 3696),
    SHEARED_GALLERY("sheared_gallery", 3.04, 3952),
    RELAY_SHELTER("relay_shelter", 4.81, 3816);

    public static final int CYCLE_TICKS = 96_000;
    // Includes every rotated cell of the largest dock module, one step of linear travel and a collision halo.
    static final int ADMISSION_REACH = 60;
    static final double BASE_Y = ContinuumAltitudeProfile.EARTH_REFERENCE_Y + 4_032;
    private static final double TILT = 0.12;
    static final double RATE = 2 * Math.PI * 20 / CYCLE_TICKS;
    private static final double MAX_RADIUS = java.util.Arrays.stream(values()).mapToDouble(node -> node.radius).max().orElseThrow();
    public final String key;
    private final double phase, radius;

    OrbitalBeltSector(String key, double phase, double radius) {
        this.key = key;
        this.phase = phase;
        this.radius = radius;
    }

    static boolean withinActivationBand(double worldY, int activationDistance) {
        double verticalReach = MAX_RADIUS * Math.sin(TILT) + activationDistance;
        return Math.abs(worldY - BASE_Y) <= verticalReach;
    }

    AsteroidOrbitRecord initial(long worldSeed) {
        UUID id = UUID.nameUUIDFromBytes(("drmd:belt/" + worldSeed + "/" + key).getBytes(StandardCharsets.UTF_8));
        return new AsteroidOrbitRecord(id, worldSeed, 0, AsteroidOrbitRecord.Phase.ORBITING);
    }

    AsteroidOrbitRecord.Pose poseAt(AsteroidOrbitRecord record, long tick) {
        if (record.phase() != AsteroidOrbitRecord.Phase.ORBITING) throw new IllegalStateException("Physical module owns pose");
        return poseAt(Math.floorMod(record.shapeSeed(), CYCLE_TICKS), tick);
    }

    public AsteroidOrbitRecord.Pose poseAt(int cycleOffset, double worldTick) {
        double initial = cycleOffset / (double) CYCLE_TICKS;
        double tickInCycle = worldTick % CYCLE_TICKS;
        double fraction = (tickInCycle < 0 ? tickInCycle + CYCLE_TICKS : tickInCycle) / CYCLE_TICKS;
        double angle = phase + 2 * Math.PI * (initial + fraction);
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double dy = Math.sin(TILT), dz = Math.cos(TILT);
        var centre = new Vec3d(radius * cos, BASE_Y + radius * sin * dy, radius * sin * dz);
        var velocity = new Vec3d(-sin, cos * dy, cos * dz).multiply(radius * RATE);
        var rotation = new Quat(0, -Math.sin(angle / 2), 0, Math.cos(angle / 2));
        return new AsteroidOrbitRecord.Pose(centre, rotation, velocity, new Vec3d(0, -RATE, 0));
    }

    public static boolean isWing(int member) {
        return member >= CitadelMount.FIRST && member < CitadelMount.FIRST + 4;
    }

    public int maxMember() {
        return this == LASER_DOCK ? CitadelMount.FIRST + 3 : BeltArcMember.COUNT;
    }

    public int geometryPrototype(int member) {
        if (member < 0 || member > maxMember()) throw new IllegalArgumentException("Invalid sector member");
        if (OrbitalStationPage.isPage(member)) return BeltArcMember.COUNT + OrbitalStationPage.geometryPage(OrbitalStationPage.number(member));
        return member;
    }

    public List<BlockBodyEntity.Cell> orbitalGeometry(int member) {
        if (member < 0 || member > maxMember()) throw new IllegalArgumentException("Invalid sector member");
        if (isWing(member)) return CitadelWing.cells(member - CitadelMount.FIRST);
        if (OrbitalStationPage.isPage(member)) return OrbitalStationPage.cells(OrbitalStationPage.number(member));
        if (member != 0) return BeltArcMember.geometry(this, member);
        if (this != LASER_DOCK) return boardingModule();
        var geometry = new java.util.ArrayList<>(boardingModule());
        for (var cell : OrbitalStationEngineering.cells()) {
            geometry.add(new BlockBodyEntity.Cell(cell.pos().add(OrbitalStationEngineering.OFFSET), cell.state()));
        }
        return List.copyOf(geometry);
    }

    public List<BlockBodyEntity.Cell> boardingModule() {
        var cells = new LinkedHashMap<BlockPos, BlockState>();
        // An open gallery, a dorsal spine and dock rails survive to different extents at each site.
        for (int z = -5; z <= 5; z++) {
            for (int x = -4; x <= 4; x++) {
                if (deckAt(x, z)) {
                    cells.put(new BlockPos(x, 0, z), Blocks.OXIDIZED_COPPER.getDefaultState());
                    if (Math.abs(x) == 4 && Math.abs(z) != 5) {
                        cells.put(new BlockPos(x, 1, z), Blocks.PRISMARINE_BRICKS.getDefaultState());
                    }
                }
            }
        }
        int mastHeight = switch (this) {
            case LASER_DOCK -> 7;
            case BROKEN_SPINDLE -> 10;
            case SHEARED_GALLERY -> 2;
            case RELAY_SHELTER -> 4;
        };
        for (int y = 1; y <= mastHeight; y++) {
            cells.put(new BlockPos(0, y, -3), Blocks.IRON_BLOCK.getDefaultState());
        }
        if (this == LASER_DOCK) {
            cells.put(OrbitalStationLaser.EMITTER, ModWorldBlocks.SHIP_LASER.getDefaultState().with(Properties.FACING, Direction.DOWN));
            cells.put(new BlockPos(0, 1, 0), ModWorldBlocks.SHIP_CONTROL_CORE.getDefaultState());
            for (int x : new int[]{-3, 3}) {
                for (int z : new int[]{-4, 4}) {
                    cells.put(new BlockPos(x, 0, z), ModWorldBlocks.SHIP_THRUSTER.getDefaultState());
                }
            }
            cells.put(new BlockPos(0, 1, 5), ModWorldBlocks.SHIP_LASER.getDefaultState().with(Properties.FACING, Direction.SOUTH));
            cells.put(new BlockPos(0, 2, 5), Blocks.LEVER.getDefaultState().with(Properties.BLOCK_FACE, BlockFace.FLOOR));
        }
        if (this == RELAY_SHELTER) {
            for (int y = 1; y <= 3; y++) {
                cells.put(new BlockPos(2, y, -3), Blocks.PRISMARINE_BRICKS.getDefaultState());
            }
            for (int x = 0; x <= 2; x++) {
                cells.put(new BlockPos(x, 3, -3), Blocks.IRON_BLOCK.getDefaultState());
                cells.put(new BlockPos(x, 3, -2), Blocks.IRON_BLOCK.getDefaultState());
            }
        }
        if (this == LASER_DOCK || this == RELAY_SHELTER) {
            cells.put(new BlockPos(0, mastHeight, -3), Blocks.SEA_LANTERN.getDefaultState());
        }
        if (this != LASER_DOCK) CitadelRuin.complete(this, cells);
        return cells.entrySet().stream().map(entry -> new BlockBodyEntity.Cell(entry.getKey(), entry.getValue())).toList();
    }

    private boolean deckAt(int x, int z) {
        return switch (this) {
            case LASER_DOCK -> true;
            case BROKEN_SPINDLE -> Math.abs(x) <= 1 || (z <= 0 && z >= -2);
            case SHEARED_GALLERY -> x == -4 || z <= -2 || (z <= 2 && x <= 1);
            case RELAY_SHELTER -> z <= -1 && x >= -2;
        };
    }
}
