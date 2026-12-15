package com.terminaldetector.drmd.world.build;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.Properties;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/** Fixed-width free-space scaffold with the same cells in the client preview and the physical body. */
public final class OrbitalConstruction {
    private static final double MAX_REACH = 32;

    public enum Admission {
        READY, REQUIRES_ORBIT, NO_PERMISSION, NO_MATERIAL, OUT_OF_REACH, UNLOADED, OCCUPIED, CHANGED
    }

    private record Motion(Vec3d velocity, Vec3d spin) {}

    private OrbitalConstruction() {}

    /** Vertical-only compatibility check for older callers on the polar axis. */
    public static boolean inOrbit(World world, double y) {
        return ContinuumAltitudeProfile.applies(world)
            && y >= world.getBottomY() && y < world.getTopY() && FlightEnvironment.ambientGravity(world, y) == 0;
    }

    /** Equatorial open space can be hundreds of thousands of blocks below world zero. */
    public static boolean inOrbit(World world, Vec3d position) {
        return ContinuumAltitudeProfile.applies(world)
            && position.y >= world.getBottomY() && position.y < world.getTopY()
            && FlightEnvironment.ambientGravity(world, position) == 0;
    }

    public static int length(ConstructLaserTier tier) {
        return switch (tier) {
            case GREEN -> 8;
            case YELLOW -> 12;
            case BLUE -> 16;
            case PURPLE -> 24;
        };
    }

    public static List<BlockPos> positions(PlayerEntity player, ConstructLaserTier tier) {
        return positions(player.getEyePos(), ConstructShapes.aim(player), tier);
    }

    static List<BlockPos> positions(Vec3d eye, Vec3d aim, ConstructLaserTier tier) {
        double squared = aim.lengthSquared();
        if (!Double.isFinite(squared) || squared < 1e-8) return List.of();
        Vec3d direction = aim.normalize();
        Direction axis = Direction.getFacing(direction.x, direction.y, direction.z);
        BlockPos first = BlockPos.ofFloored(eye.add(direction.multiply(6)));
        int length = length(tier);
        var cells = new ArrayList<BlockPos>(length);
        for (int i = 0; i < length; i++) cells.add(first.offset(axis, i));
        return List.copyOf(cells);
    }

    public static Admission preview(World world, PlayerEntity player, ConstructLaserTier tier, List<BlockPos> cells) {
        return evaluate(world, player, tier, cells, material(player, cells));
    }

    static Admission place(ServerPlayerEntity player, ConstructLaserTier tier, List<BlockPos> cells) {
        var world = player.getServerWorld();
        var state = material(player, cells);
        var admission = evaluate(world, player, tier, cells, state);
        if (admission != Admission.READY) return admission;

        ItemStack held = player.getOffHandStack();
        int count = held.getCount();
        boolean creative = player.getAbilities().creativeMode;
        BlockPos origin = boundsOrigin(cells);
        var local = cells.stream().map(p -> new BlockBodyEntity.Cell(p.subtract(origin), state)).toList();
        Vec3d at = Vec3d.of(origin);
        Motion inherited = inheritedMotion(player, at);
        BlockBodyEntity body;
        try {
            body = BlockBodyEntity.createOrbitalConstruction(world, local, at, inherited.velocity(), inherited.spin());
        } catch (IllegalStateException failure) {
            DescentMod.LOGGER.warn("Could not spawn orbital construction for {}", player.getUuid(), failure);
            return Admission.CHANGED;
        }
        // Spawn callbacks can revoke the action or replace the inventory stack.
        if (body.isRemoved() || player.isRemoved() || player.getWorld() != world || player.isSpectator()
                || !player.getAbilities().allowModifyWorld || creative != player.getAbilities().creativeMode
                || player.getOffHandStack() != held || held.getCount() != count) {
            body.discard();
            return Admission.CHANGED;
        }
        if (!creative) {
            held.decrement(cells.size());
            player.getInventory().markDirty();
        }
        body.attributeOrbitalImpact(player);
        return Admission.READY;
    }

    private static BlockState material(PlayerEntity player, List<BlockPos> cells) {
        var block = AdaptivePlacement.resolveMaterial(player, true);
        if (block == null || cells.size() < 2) return null;
        var state = block.getDefaultState();
        if (state.contains(Properties.AXIS)) {
            var delta = cells.getLast().subtract(cells.getFirst());
            state = state.with(Properties.AXIS, Direction.getFacing(delta.getX(), delta.getY(), delta.getZ()).getAxis());
        }
        if (NaturalGeometry.applies(state)) state = OrganicMaterials.rigid(state);
        if (state == null || state.hasBlockEntity() || !state.getFluidState().isEmpty()
            || !state.isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN) || !BlockBodyEntity.supports(state)
            || state.isOf(ModWorldBlocks.SHIP_THRUSTER) || state.isOf(ModWorldBlocks.SHIP_CONTROL_CORE)
            || state.isOf(ModWorldBlocks.SHIP_LASER) || state.isOf(ModWorldBlocks.SHIP_ROCKET)
            || state.isOf(ModWorldBlocks.UNSTABLE_REACTOR)
            || state.getBlock() instanceof com.terminaldetector.drmd.world.reactor.ReactorPartBlock) return null;
        return state;
    }

    private static Admission evaluate(World world, PlayerEntity player, ConstructLaserTier tier,
                                      List<BlockPos> cells, BlockState material) {
        if (!inOrbit(world, player.getEyePos())) return Admission.REQUIRES_ORBIT;
        if (!player.isAlive() || player.isSpectator() || !player.getAbilities().allowModifyWorld) return Admission.NO_PERMISSION;
        if (!isFootprint(cells, tier)) return Admission.CHANGED;
        ItemStack held = player.getOffHandStack();
        if (material == null || held.contains(DataComponentTypes.BLOCK_ENTITY_DATA) || held.contains(DataComponentTypes.CONTAINER)
            || (!player.getAbilities().creativeMode && held.getCount() < cells.size())) return Admission.NO_MATERIAL;

        Vec3d eye = player.getEyePos();
        for (BlockPos cell : cells) {
            if (eye.squaredDistanceTo(cell.toCenterPos()) > MAX_REACH * MAX_REACH || world.isOutOfHeightLimit(cell)
                || !world.getWorldBorder().contains(cell)) return Admission.OUT_OF_REACH;
            if (!inOrbit(world, cell.toCenterPos())) return Admission.REQUIRES_ORBIT;
            if (!WorldEditSafety.neighbourhoodLoaded(world, cell)) return Admission.UNLOADED;
            if (!world.canPlayerModifyAt(player, cell)) return Admission.NO_PERMISSION;
            if (!world.getBlockState(cell).isAir()) return Admission.OCCUPIED;
        }
        Vec3d front = cells.getFirst().toCenterPos();
        if (!WorldEditSafety.loadedSegment(world, eye, front)) return Admission.UNLOADED;
        if (world.raycast(new RaycastContext(eye, front, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, player)).getType() != HitResult.Type.MISS) return Admission.OCCUPIED;
        for (BlockBodyEntity obstacle : BodySpatialIndex.query(world, new Box(eye, front).expand(1e-4))) {
            if (obstacle.physicsRaycast(eye, front).isPresent()) return Admission.OCCUPIED;
        }

        Box volume = new Box(Vec3d.of(cells.getFirst()), Vec3d.of(cells.getLast()));
        volume = new Box(volume.minX, volume.minY, volume.minZ, volume.maxX + 1, volume.maxY + 1, volume.maxZ + 1).contract(1e-6);
        if (world.getBlockCollisions(player, volume).iterator().hasNext()) return Admission.OCCUPIED;
        var box = OrientedBox.axisAligned(new BodyBounds(BoardingSystem.pure(new Vec3d(volume.minX, volume.minY, volume.minZ)),
            BoardingSystem.pure(new Vec3d(volume.maxX, volume.maxY, volume.maxZ))));
        if (!world.getOtherEntities(null, volume, e -> !(e instanceof BlockBodyEntity) && e.isAlive() && !e.isSpectator()).isEmpty())
            return Admission.OCCUPIED;
        for (BlockBodyEntity body : BodySpatialIndex.query(world, volume)) {
            if (body.collisionQuery().contacts(box, 0).stream().anyMatch(hit -> hit.penetration() > 1e-6)) return Admission.OCCUPIED;
        }
        return Admission.READY;
    }

    static boolean isFootprint(List<BlockPos> cells, ConstructLaserTier tier) {
        if (cells.size() != length(tier)) return false;
        BlockPos first = cells.getFirst(), delta = cells.getLast().subtract(first);
        var axis = Direction.getFacing(delta.getX(), delta.getY(), delta.getZ());
        for (int i = 1; i < cells.size(); i++) {
            if (!cells.get(i).equals(first.offset(axis, i))) return false;
        }
        return true;
    }

    private static BlockPos boundsOrigin(List<BlockPos> cells) {
        BlockPos first = cells.getFirst(), last = cells.getLast();
        return new BlockPos(Math.min(first.getX(), last.getX()), Math.min(first.getY(), last.getY()), Math.min(first.getZ(), last.getZ()));
    }

    private static Motion inheritedMotion(ServerPlayerEntity player, Vec3d at) {
        var vehicle = player.getVehicle();
        if (vehicle instanceof PhysicsTarget target) return pointMotion(target, at);
        if (vehicle != null) return new Motion(vehicle.getVelocity().multiply(20), Vec3d.ZERO);
        if (BoardingSystem.drives(player)) {
            var state = BoardingSystem.state(player);
            if (state != null && state.grounded()) {
                var support = BodySpatialIndex.find(player.getWorld(), state.support()).orElse(null);
                if (support != null) return pointMotion(support, at);
            }
        }
        return new Motion(player.getVelocity().multiply(20), Vec3d.ZERO);
    }

    private static Motion pointMotion(PhysicsTarget target, Vec3d at) {
        var spin = target.physicsAngularVelocity();
        return new Motion(target.physicsVelocity().add(spin.crossProduct(at.subtract(target.physicsCentre()))), spin);
    }
}
