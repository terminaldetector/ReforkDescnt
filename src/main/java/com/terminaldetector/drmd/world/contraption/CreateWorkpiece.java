package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Collection;
import java.util.HashSet;

/** Cold, wrench-built workpieces stay BlockBodies during motion. The shaft supplies
 * motion through the existing drive. No virtual Create level owns a duplicate mask. */
public final class CreateWorkpiece {
    public enum Result { LANDED, UNSUPPORTED, BUSY, ALIGN, BLOCKED, GLUE }
    private CreateWorkpiece() {}

    /** Never take a selection into the special mount workflow if it cannot later
     * land. Carriers have already passed the authoritative geometry check here. */
    public static boolean supportsSelection(Collection<BlockState> states) {
        int bearings = 0;
        for (var state : states) {
            if (CreateAssembly.ownsGeometry(state)) continue;
            if (!supports(state)) return false;
            if (state.getBlock() instanceof MechanicalBearingBlock && !state.contains(net.minecraft.state.property.Properties.POWER))
                bearings++;
        }
        return bearings == 1;
    }

    private static boolean supports(BlockState state) {
        if (CreateAssembly.shaft(state)) return true;
        if (state.hasBlockEntity() || state.getBlock() instanceof net.minecraft.block.BlockEntityProvider
                || StructuralMaterials.wet(state) || CreateAssembly.protectedComponent(state)) return false;
        if (state.getBlock() instanceof MechanicalBearingBlock || BlockBodyEntity.canCutMaterial(state)) return true;
        // State-only fittings follow their mount, including Create's passive casings,
        // panes, girders and cut stone. Kinetic networks remain in the world.
        if (CreateAssembly.classify(state)==CreateAssembly.Kind.MATERIAL) return true;
        return BlastStructuralCollapse.inert(state) && (BodyLocalDoors.supports(state)
                || BodyLocalHatches.supports(state) || BodyLocalGates.supports(state)
                || state.getBlock() instanceof net.minecraft.block.SlabBlock
                || state.getBlock() instanceof net.minecraft.block.StairsBlock
                || state.getBlock() instanceof net.minecraft.block.PaneBlock
                || !StructuralMaterials.terrain(state) && state.getEntries().isEmpty());
    }

    /** Called by the validated bearing interaction. A stopped stage can release its
     * single joint on commit. A refused placement keeps the stage and joint intact. */
    public static Result dock(ServerPlayerEntity player, BlockBodyEntity body, BlockPos bearing) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread() || world.restoringBlockSnapshots
                || BodySpatialIndex.find(world, body.getId()).orElse(null) != body
                || body.getClass() != BlockBodyEntity.class || body.isOrbitalConstruction()
                || body.cells().size() > 4096 || !(body.getLocalBlock(bearing).getBlock() instanceof MechanicalBearingBlock)
                || body.controlCore().bound() || body.hasPassengerField()) return Result.UNSUPPORTED;

        if (body.hasPassengers() || body.hasVehicle() || FragmentCarry.held(body.getUuid())
                || GravyPhysics.held(body.getUuid())) return Result.BUSY;
        for (var rider : BoardingSystem.players(world)) {
            var state = BoardingSystem.state(rider);
            if (state != null && (state.support() == body.getId() || state.gravityOwner() == body.getId()))
                return Result.BUSY;
        }
        var registry = BodyJointRegistry.get(world);
        var mount = registry.worldBearing(body.getUuid());
        var links = registry.forBody(body.getUuid());
        if (mount!=null && (!links.isEmpty() || !mount.mayLand(player,body,bearing))) return Result.BUSY;
        if (links.size() > 1) return Result.BUSY;
        for (var link : links) {
            boolean first = link.a().body().equals(body.getUuid());
            var local = first ? link.a() : link.b();
            var remote = first ? link.b() : link.a();
            var base = BodySpatialIndex.find(world, remote.body()).orElse(null);
            if (!link.blockDriven() || !local.cell().equals(bearing) || link.speed() != 0 || base == null
                    || !WorldEditSafety.mayChange(world, BlockPos.ofFloored(base.localToWorld(Vec3d.ofCenter(remote.cell()))), player))
                return Result.BUSY;
        }

        var grid = BodyLanding.Grid.nearest(body);
        var q = grid.turn().quaternion;
        var r = body.rotation();
        // Checking centres alone would miss a rotor turning around a row of coaxial cells.
        if (!(Math.abs(q.x()*r.x()+q.y()*r.y()+q.z()*r.z()+q.w()*r.w()) >= Math.cos(Math.toRadians(2)))
                || !(body.physics().angularVelocity().lengthSquared() <= .01)) return Result.ALIGN;
        var cells = new HashSet<BlockPos>();
        var doors = new java.util.HashMap<BlockPos,BlockState>();
        int x0=Integer.MAX_VALUE, y0=x0, z0=x0, x1=Integer.MIN_VALUE, y1=x1, z1=x1;
        for (var cell : body.cells()) {
            if (body.materialDamage(cell.pos()) != 0 || !supports(cell.state())) return Result.UNSUPPORTED;
            var p = grid.at(cell.pos());
            BlockState target;
            try { target = BodyLanding.landingState(cell.state(),grid.turn()); }
            catch (IllegalArgumentException cannotTurn) { return Result.ALIGN; }
            if (BodyLocalDoors.supports(target)) doors.put(p,target);
            var point = body.localToWorld(Vec3d.ofCenter(cell.pos()));
            if (!(point.squaredDistanceTo(Vec3d.ofCenter(p)) <= .125*.125)
                    || !(body.surfaceVelocityAt(point).lengthSquared() <= .1*.1)) return Result.ALIGN;
            x0=Math.min(x0,p.getX()); y0=Math.min(y0,p.getY()); z0=Math.min(z0,p.getZ());
            x1=Math.max(x1,p.getX()); y1=Math.max(y1,p.getY()); z1=Math.max(z1,p.getZ());
            if (x1-x0>=16 || y1-y0>=16 || z1-z0>=16) return Result.UNSUPPORTED;
            if (!WorldEditSafety.mayChange(world,p,player) || !world.getBlockState(p).isAir()) return Result.BLOCKED;
            cells.add(p);
        }

        if (!BodyLocalDoors.completeSelection(doors)) return Result.UNSUPPORTED;
        try {
            var min = new BlockPos(x0,y0,z0);
            var max = new BlockPos(x1,y1,z1);
            CreateAssembly.rejectGlue(world,cells,min,max);
            if (occupied(world,body,new Box(min).union(new Box(max)),cells)) return Result.BLOCKED;
            body.disassemble();
            return Result.LANDED;
        } catch (CreateAssembly.GlueConflict conflict) {
            return Result.GLUE;
        } catch (IllegalArgumentException | IllegalStateException failure) {
            if (body.isRemoved() || failure.getSuppressed().length != 0) throw failure;
            return Result.BLOCKED;
        }
    }

    private static boolean occupied(ServerWorld world, BlockBodyEntity moving, Box area, Collection<BlockPos> cells) {
        // Query the broadphase once. The base bearing touches the destination but its
        // broad-phase sphere overlaps it, so test the actual compound at each candidate.
        var actors = BodySpatialIndex.otherEntities(world,moving,area,e -> e.isAlive() && !e.isSpectator());
        for (var actor : actors) {
            var query = actor instanceof BlockBodyEntity other ? other.collisionQuery() : null;
            var box = actor.getBoundingBox();
            for (var cell : cells) {
                var volume = new Box(cell).contract(1e-6);
                if (query == null) {
                    if (box.intersects(volume)) return true;
                } else {
                    var cube = OrientedBox.axisAligned(new BodyBounds(new Vec3(volume.minX,volume.minY,volume.minZ),
                            new Vec3(volume.maxX,volume.maxY,volume.maxZ)));
                    if (query.hasContact(cube,0)) return true;
                }
            }
        }
        return false;
    }
}
