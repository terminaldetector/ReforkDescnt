package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.WorldBearing;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.BlockPos;
import java.util.List;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** The bearing at the rear of sector zero. The first freight deck is flush
 * with the keel, its +Y extends outwards and the fixed lens faces inwards. */
final class HaloFrame {
    static final int KEEL = 76;
    private static final int ORIGIN = KEEL + 1 - OrbitalStationPage.FIRST_Y;
    // Distinct from Long.MIN_VALUE, which means a temporarily unloaded ship.
    private static final long EQUATOR=Long.MIN_VALUE+1;
    private static final Vec3 VERTICAL = new Vec3(0,1,0);
    private static final Quat OUT = ImmPtlQuaternions.rotationByDegrees(new Vec3(0,0,1), -90);

    private HaloFrame() {}

    static AsteroidOrbitSystem.BeltStationFrame at(World world) {
        return at(EarthHalo.scaleOf(world), EarthHalo.deckY(world));
    }

    static AsteroidOrbitSystem.BeltStationFrame at(PlanetScale scale, int deckY) {
        // Grid corners: local X=0 maps to the interval [deckY,deckY+1].
        var origin = new Vec3d(EarthHalo.radius(scale)+ORIGIN, deckY+1, 3);
        return pinned(new AsteroidOrbitRecord.Pose(origin, OUT, Vec3d.ZERO, Vec3d.ZERO));
    }

    private static AsteroidOrbitSystem.BeltStationFrame pinned(AsteroidOrbitRecord.Pose pose) {
        return new AsteroidOrbitSystem.BeltStationFrame(EQUATOR,pose);
    }

    static boolean fixed(AsteroidOrbitSystem.BeltStationFrame frame) {
        return frame.worldTick()==EQUATOR;
    }

    static List<BlockBodyEntity.Cell> keelCells(List<BlockBodyEntity.Cell> freight) {
        var coupling=ModWorldBlocks.MECHANICAL_BEARING.getDefaultState().with(Properties.FACING,Direction.DOWN);
        return freight.stream().map(cell->cell.pos().equals(OrbitalStationPage.BOTTOM_SOCKET)
                ? new BlockBodyEntity.Cell(cell.pos(),coupling) : cell).toList();
    }

    static void berth(ServerWorld world,BlockBodyEntity body) {
        var socket=EarthHalo.worldPos(world,0,-3,-KEEL,-3);
        // Old generated keels may not have a bearing. Do not replace player
        // blocks or force a joint there. Later detachment also stays permanent.
        WorldBearing.mountPassive(world,body,socket,OrbitalStationPage.BOTTOM_SOCKET,Direction.EAST,Direction.DOWN);
    }

    /** Salvage sits just outside the static wreckage in each twelve-degree
     * break. Materialised grids retain their own poses and never follow this datum. */
    static AsteroidOrbitRecord.Pose wreck(AsteroidOrbitSystem.BeltStationFrame frame,
                                         OrbitalBeltSector sector,int member) {
        int span=BeltArcMember.COUNT;
        double offset = member==0 ? 0 : (member-(span+1)*.5)*9.0/span;
        double angle = (sector.ordinal()+.5)*360/EarthHalo.SECTORS + offset;
        var origin=frame.pose().centre();
        double radius=origin.x-ORIGIN+144;
        double a=Math.toRadians(angle);
        var centre=new Vec3d(radius*Math.cos(a),origin.y-1+(member%3-1)*64,radius*Math.sin(a));
        var q=ImmPtlQuaternions.hamiltonProduct(
                ImmPtlQuaternions.rotationByDegrees(VERTICAL,-angle), OUT.inverse()).normalized();
        return new AsteroidOrbitRecord.Pose(centre, q, Vec3d.ZERO, Vec3d.ZERO);
    }

    static BlockPos terminal(AsteroidOrbitSystem.BeltStationFrame frame, int wing) {
        var pose=CitadelMount.ALL[wing].pose(frame.pose());
        var cell=CitadelWing.switchPos(wing);
        var offset=pose.rotation().rotate(new Vec3(cell.getX()+.5,cell.getY()+.5,cell.getZ()+.5));
        return BlockPos.ofFloored(pose.centre().add(offset.x(),offset.y(),offset.z()));
    }
}
