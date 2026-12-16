package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem;
import com.terminaldetector.drmd.world.contraption.mechanism.ShaftDrive;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.UUID;

/** A stationary Ungravity bearing backed directly by an existing Create shaft.
 * Only the workpiece moves. Real world blocks retain the shaft and its network.
 * The registry stores the socket and frame, never cached RPM. */
public record WorldBearing(UUID owner, BlockPos socket, BlockPos cell, Direction outward,
                           Direction localFace, boolean slider, Quat localFrame) {
    private static final Vec3 X = new Vec3(1,0,0), ZERO = new Vec3(0,0,0);

    public WorldBearing {
        socket=socket.toImmutable();
        cell=cell.toImmutable();
        double norm=localFrame.x()*localFrame.x()+localFrame.y()*localFrame.y()
                +localFrame.z()*localFrame.z()+localFrame.w()*localFrame.w();
        if (!BlockBodyEntity.validLocal(cell) || !(Math.abs(norm-1)<1e-6)
                || localFrame.rotate(X).dot(axis(localFace))>-.999)
            throw new IllegalArgumentException("Invalid stationary bearing frame");
    }

    private static Vec3 axis(Direction side) {
        return new Vec3(side.getOffsetX(),side.getOffsetY(),side.getOffsetZ());
    }

    private static Vec3 face(BlockPos p, Direction side) {
        return new Vec3(p.getX()+.5,p.getY()+.5,p.getZ()+.5).plus(axis(side).scaled(.5));
    }

    private boolean matches(BlockState state, Direction side) {
        return state.isOf(slider ? ModWorldBlocks.SLIDING_BEARING : ModWorldBlocks.MECHANICAL_BEARING)
                && state.get(MechanicalBearingBlock.FACING)==side;
    }

    boolean supportedBy(BlockBodyEntity body) {
        return matches(body.getLocalBlock(cell),localFace);
    }

    WorldBearing migrate(UUID newOwner) {
        return new WorldBearing(newOwner,socket,cell,outward,localFace,slider,localFrame);
    }

    /** A freshly materialised static-world coupling has no Create motor.
     * Both real bearing faces must already match. Never seek or pull in a hull. */
    public static boolean mountPassive(ServerWorld world, BlockBodyEntity body, BlockPos socket,
                                       BlockPos cell, Direction outward, Direction localFace) {
        if (!world.getServer().isOnThread() || body.getWorld()!=world || body.isRemoved()
                || body.hasPassengers() || body.hasVehicle() || body.controlCore().bound()
                || body.physics().angularVelocity().lengthSquared()>1e-8
                || body.physics().linearVelocity().lengthSquared()>1e-8) return false;
        var frame=ImmPtlQuaternions.hamiltonProduct(body.rotation().inverse(),
                PortalTransform.rotationBetween(X,axis(outward))).normalized();
        if (frame.rotate(X).dot(axis(localFace))>-.999) return false;
        var candidate=new WorldBearing(body.getUuid(),socket,cell,outward,localFace,false,frame);
        return candidate.status(world,body)==Status.READY && BodyJointRegistry.get(world).mount(body,candidate);
    }

    /** Require two actual meeting faces before admission. A socket never catches
     * a passing hull, reaches across a gap or aligns a body by teleporting it. */
    public static boolean mount(ServerPlayerEntity player, BlockBodyEntity body, BlockPos cell) {
        var world=player.getServerWorld();
        if (!world.getServer().isOnThread() || world.restoringBlockSnapshots || body.getClass()!=BlockBodyEntity.class
                || body.isOrbitalConstruction() || body.controlCore().bound() || body.hasVehicle()
                || body.hasPassengers() || body.getWorld()!=world || FragmentCarry.held(body.getUuid())
                || com.terminaldetector.drmd.physics.GravyPhysics.held(body.getUuid())
                || BodySpatialIndex.find(world,body.getUuid()).orElse(null)!=body) return false;
        var state=body.getLocalBlock(cell);
        boolean linear=state.isOf(ModWorldBlocks.SLIDING_BEARING);
        if (!linear && !state.isOf(ModWorldBlocks.MECHANICAL_BEARING)) return false;
        var local=state.get(MechanicalBearingBlock.FACING);
        var towards=body.rotation().rotate(axis(local)).scaled(-1);
        var out=Direction.getFacing(towards.x(),towards.y(),towards.z());
        if (!(towards.dot(axis(out))>=.99999)) return false;
        var point=body.massPosition().plus(body.rotation().rotate(face(cell,local).minus(body.localCentre())));
        var at=point.minus(axis(out).scaled(.5));
        var socket=BlockPos.ofFloored(at.x(),at.y(),at.z());
        if (!(point.minus(face(socket,out)).lengthSquared()<=.0016)
                || body.physics().velocityAtPoint(point.minus(body.massPosition())).lengthSquared()>.015625
                || body.physics().angularVelocity().lengthSquared()>.01
                || !WorldEditSafety.mayChange(world,socket,player)
                || !WorldEditSafety.mayChange(world,socket.offset(out.getOpposite()),player)) return false;
        var frame=ImmPtlQuaternions.hamiltonProduct(body.rotation().inverse(),PortalTransform.rotationBetween(X,axis(out)));
        var candidate=new WorldBearing(body.getUuid(),socket,cell,out,local,linear,frame.normalized());
        if (!candidate.matches(world.getBlockState(socket),out) || !Double.isFinite(candidate.target(world))) return false;
        return BodyJointRegistry.get(world).mount(body,candidate);
    }

    /** Impact per input RPM for an optional physical coupling. Use the screw's
     * translated mass or the rotor's inertia about the real bearing axis. The
     * coefficient is a game balance value. Create applies absolute RPM exactly once. */
    public float loadPerRpm(BlockBodyEntity body) {
        if (!owner.equals(body.getUuid()) || !supportedBy(body)) return 0;
        var physics=body.physics();
        double load=physics.mass();
        if (!slider) {
            var along=axis(localFace);
            var arm=face(cell,localFace).minus(body.localCentre());
            load=along.dot(physics.inertia().transform(along))
                    + physics.mass()*arm.cross(along).lengthSquared();
        }
        if (!(load>0) || !Double.isFinite(load)) return 0;
        return (float)Math.min(256,1+Math.ceil(Math.sqrt(load)*4)*.25);
    }

    private double target(ServerWorld world) {
        return ShaftDrive.worldTarget(world,socket.offset(outward.getOpposite()),outward,slider);
    }

    enum Status { PENDING, RELEASE, READY }

    Status status(ServerWorld world, BlockBodyEntity body) {
        if (!supportedBy(body)) return Status.RELEASE;
        // Refuse a stale/corrupted binding instead of dragging a remote owner
        // to a saved position. Only a lead screw permits an axial separation.
        var offset=body.massPosition().plus(body.rotation().rotate(face(cell,localFace).minus(body.localCentre())))
                .minus(face(socket,outward));
        var normal=axis(outward);
        if (slider) offset=offset.minus(normal.scaled(Math.clamp(offset.dot(normal),0,MechanicalBearingSystem.LINEAR_TRAVEL)));
        if (!(offset.lengthSquared()<=.015625 && body.rotation().rotate(axis(localFace)).dot(normal)<-.99)
                || world.isOutOfHeightLimit(socket) || !world.getWorldBorder().contains(socket)) return Status.RELEASE;
        var state=WorldAccess.of(world).readIfLoaded(socket);
        if (state.isEmpty()) return Status.PENDING;
        return matches(state.get(),outward) ? Status.READY : Status.RELEASE;
    }

    /** Include the screw base in the existing hull lease, even when extended
     * across a section boundary. A stale save must not introduce a remote lease. */
    BodyBounds withSocket(BodyBounds hull) {
        int x=socket.getX(),y=socket.getY(),z=socket.getZ();
        if (!hull.intersects(x-3.,y-3.,z-3.,x+4.,y+4.,z+4.)) return hull;
        return hull.union(new BodyBounds(new Vec3(x,y,z),new Vec3(x+1.,y+1.,z+1.)));
    }

    boolean mayLand(ServerPlayerEntity player, BlockBodyEntity body, BlockPos local) {
        var world=player.getServerWorld();
        if (!cell.equals(local) || status(world,body)!=Status.READY
                || !WorldEditSafety.mayChange(world,socket,player)) return false;
        var offset=body.massPosition().plus(body.rotation().rotate(face(cell,localFace).minus(body.localCentre())))
                .minus(face(socket,outward));
        if (offset.lengthSquared()>.015625) return false;
        double speed=target(world);
        return !Double.isFinite(speed) || speed==0;
    }

    /** The massless endpoint exists only during a solve. It has no block grid,
     * entity ID, inventory, save record, chunk ticket or independently ticking logic. */
    Binding bind(ServerWorld world, BlockBodyEntity body, boolean powered) {
        double speed=powered ? target(world) : 0;
        if (!Double.isFinite(speed)) speed=0;
        var fixed=new D6PhysicsBody().withMass(0).withPosition(face(socket,outward));
        var cfg=new BodyJointConstraint.Config(slider ? BodyJointConstraint.Kind.SLIDER : BodyJointConstraint.Kind.MOTOR,
                ZERO,face(cell,localFace).minus(body.localCentre()),PortalTransform.rotationBetween(X,axis(outward)),localFrame,
                slider ? 0 : Double.NEGATIVE_INFINITY,
                slider ? MechanicalBearingSystem.LINEAR_TRAVEL : Double.POSITIVE_INFINITY,
                speed,slider ? MechanicalBearingSystem.MAX_LINEAR_FORCE : MechanicalBearingSystem.MAX_TORQUE,50000,50000);
        return new Binding(owner,fixed,body.physics(),cfg);
    }

    record Binding(UUID owner,D6PhysicsBody fixed,D6PhysicsBody moving,BodyJointConstraint.Config config) {
        BodyJointConstraint active(double step) {
            return new BodyJointConstraint(fixed,moving,config,step);
        }
        BodyJointConstraint passive(double step) {
            return step==0 ? BodyJointConstraint.velocityOnly(fixed,moving,config,.05)
                    : BodyJointConstraint.passiveContinuation(fixed,moving,config,step,.05);
        }
    }

    NbtCompound write() {
        var n=new NbtCompound();
        n.putUuid("owner",owner);
        n.putInt("x",socket.getX()); n.putInt("y",socket.getY()); n.putInt("z",socket.getZ());
        n.putInt("cell",BodyShapeCodec.pack(cell));
        n.putString("axis",outward.name()); n.putString("face",localFace.name());
        n.putBoolean("slider",slider);
        n.putDouble("qx",localFrame.x()); n.putDouble("qy",localFrame.y());
        n.putDouble("qz",localFrame.z()); n.putDouble("qw",localFrame.w());
        return n;
    }

    static WorldBearing read(NbtCompound n) {
        if (!n.containsUuid("owner") || !n.contains("x",NbtElement.INT_TYPE) || !n.contains("y",NbtElement.INT_TYPE)
                || !n.contains("z",NbtElement.INT_TYPE) || !n.contains("cell",NbtElement.INT_TYPE)
                || !n.contains("slider",NbtElement.BYTE_TYPE)) throw new IllegalArgumentException("Incomplete bearing mount");
        var cell=BodyShapeCodec.unpack(n.getInt("cell"));
        if (BodyShapeCodec.pack(cell)!=n.getInt("cell")) throw new IllegalArgumentException("Invalid bearing cell");
        return new WorldBearing(n.getUuid("owner"),new BlockPos(n.getInt("x"),n.getInt("y"),n.getInt("z")),
                cell,Direction.valueOf(n.getString("axis")),Direction.valueOf(n.getString("face")),n.getBoolean("slider"),
                new Quat(n.getDouble("qx"),n.getDouble("qy"),n.getDouble("qz"),n.getDouble("qw")));
    }
}
