package com.terminaldetector.drmd.world.contraption.mechanism;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.Objects;

/** A rear shaft socket on an existing BlockBody drive, sampled on the server before joint solve. */
public final class ShaftDrive {
    static final BooleanProperty INPUT = BooleanProperty.of("shaft_input");
    private static final Identifier WRENCH = Identifier.of("create", "wrench");
    private static final double SOCKET_TOLERANCE = .0625;
    private static final double MAX_CONTACT_SPEED = .125;
    private static volatile Reader reader;

    private ShaftDrive() {}

    /** Signed RPM towards the drive. NaN denotes an absent shaft, zero a stopped network. */
    @FunctionalInterface
    public interface Reader {
        double rpm(ServerWorld world, BlockPos shaft, Direction towardsDrive);
    }

    public static void install(Reader extension) {
        reader = Objects.requireNonNull(extension);
    }

    static boolean available() { return reader != null; }

    static boolean selected(ItemStack offHand) {
        return available() && !offHand.isEmpty() && WRENCH.equals(Registries.ITEM.getId(offHand.getItem()));
    }

    /** Preserve the distinction between an absent socket and a connected, stopped
     * gearbox during assembly. A saved mount brakes on either condition. */
    public static double worldTarget(ServerWorld world, BlockPos shaft, Direction towardsDrive, boolean slider) {
        var source=reader;
        if (source==null || !world.getServer().isOnThread()) return Double.NaN;
        double rpm=source.rpm(world,shaft,towardsDrive);
        return Double.isFinite(rpm) ? targetSpeed(rpm,slider,false) : Double.NaN;
    }

    static double sample(BlockBodyEntity body, BlockPos drive, Direction facing) {
        var source = reader;
        if (source == null || !(body.getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread())
            return Double.NaN;
        // A shaft belongs to the moving local grid until the workpiece lands.
        // Follow only coaxial plain shafts. A broken train loses power immediately.
        var back = facing.getOpposite();
        var end = drive;
        for (int i = 0; i <= 128; i++) {
            var next = end.offset(back);
            var state = body.getLocalBlock(next);
            if (state.isAir()) break;
            if (com.terminaldetector.drmd.world.contraption.CreateAssembly.shaft(state)
                    && state.get(net.minecraft.state.property.Properties.AXIS) == facing.getAxis()) {
                end = next;
                continue;
            }
            // A local manual motor is a source only, never a second network reader.
            if (!end.equals(drive) && state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.ROTARY_DRIVE)
                    && state.get(MechanicalBearingBlock.FACING)==facing && !state.get(INPUT))
                return localRpm(state.get(net.minecraft.state.property.Properties.POWER),
                        state.get(net.minecraft.state.property.Properties.INVERTED));
            return Double.NaN;
        }
        var center = body.localToWorld(Vec3d.ofCenter(end));
        var axis = center.subtract(body.localToWorld(Vec3d.ofCenter(end.offset(back))));
        var rear = center.subtract(axis.multiply(.5));
        var socket = socket(rear, axis, body.surfaceVelocityAt(rear));
        return socket == null ? Double.NaN : source.rpm(world, socket.shaft(), socket.towardsDrive());
    }

    static double localRpm(int power, boolean reversed) {
        // Same 24:1 reduction as targetSpeed. Never amplify the manual motor.
        return Math.clamp(power, 0, 15) * (reversed ? -1 : 1)
                * MechanicalBearingSystem.MAX_SPEED / 15 * 60 * 24 / (2 * Math.PI);
    }

    record Socket(BlockPos shaft, Direction towardsDrive) {}

    /** Validate the actual contact plane after body rotation, including off-centre motion. */
    static Socket socket(Vec3d rear, Vec3d axis, Vec3d velocity) {
        if (!(velocity.lengthSquared() <= MAX_CONTACT_SPEED * MAX_CONTACT_SPEED)) return null;
        var toward = Direction.getFacing(axis);
        var normal = Vec3d.of(toward.getVector());
        if (!(normal.dotProduct(axis) >= .999)) return null;
        var shaft = BlockPos.ofFloored(rear.subtract(normal.multiply(.5)));
        var port = Vec3d.ofCenter(shaft).add(normal.multiply(.5));
        return rear.squaredDistanceTo(port) <= SOCKET_TOLERANCE * SOCKET_TOLERANCE ? new Socket(shaft, toward) : null;
    }

    /** Create 6 gearbox outputs use the input port as reference. Both opposite
     * ports on a cross-axis pair turn the same way viewed from outside the box.
     * The adapter converts world-axis RPM into the drive's frame exactly once. */
    public static float gearboxModifier(Direction input, Direction output) {
        if (input.getAxis() == output.getAxis()) return input == output ? 1 : -1;
        return input.getDirection() == output.getDirection() ? -1 : 1;
    }

    /** Rotary reducer 24:1 or lead screw advancing a quarter block per revolution. */
    static double targetSpeed(double rpm, boolean linear, boolean inverted) {
        if (!Double.isFinite(rpm) || rpm == 0) return 0;
        double speed = rpm / 60 * (linear ? .25 : 2 * Math.PI / 24);
        double limit = linear ? MechanicalBearingSystem.MAX_LINEAR_SPEED : MechanicalBearingSystem.MAX_SPEED;
        return Math.clamp(inverted ? -speed : speed, -limit, limit);
    }
}
