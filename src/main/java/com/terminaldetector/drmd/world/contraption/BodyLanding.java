package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import com.terminaldetector.drmd.hyrender.core.RubblePile;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.DrmdServerConfig;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.StairShape;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.Direction;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlAARotation;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.store.SurfaceIngest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A grid landing changes ownership of every cell, including the holes in it. */
final class BodyLanding {
    private BodyLanding() {}

    record Grid(ImmPtlAARotation turn, BlockPos origin) {
        static Grid nearest(BlockBodyEntity body) {
            var pose = body.rotation();
            var turn = Arrays.stream(ImmPtlAARotation.values()).max(Comparator.comparingDouble(r -> {
                var q = r.quaternion;
                return Math.abs(q.x()*pose.x()+q.y()*pose.y()+q.z()*pose.z()+q.w()*pose.w());
            })).orElseThrow();
            var pivot = body.massPosition().minus(turn.quaternion.rotate(body.localCentre().minus(new Vec3(.5,.5,.5))));
            return new Grid(turn, BlockPos.ofFloored(pivot.x(), pivot.y(), pivot.z()));
        }

        BlockPos at(BlockPos local) {
            return origin.add(turn.transform(local));
        }

        private Destination destination(BlockBodyEntity.Cell cell) {
            var material = landingState(cell.state(), turn);
            return new Destination(at(cell.pos()), material, cell.cut() == null ? null : rotate(cell.cut(), turn));
        }
    }

    /** The block palette and occupancy must undergo the same proper rotation.
     * Reject placements the vanilla palette cannot express before the first write. */
    static BlockState landingState(BlockState state, ImmPtlAARotation turn) {
        if (turn == ImmPtlAARotation.IDENTITY) return state;
        if (state.contains(Properties.FACING))
            return state.with(Properties.FACING,turn.transformDirection(state.get(Properties.FACING)));
        if (state.contains(Properties.AXIS)) {
            var axis = switch (state.get(Properties.AXIS)) {
                case X -> turn.transformedX;
                case Y -> turn.transformedY;
                case Z -> turn.transformedZ;
            };
            return state.with(Properties.AXIS, axis.getAxis());
        }
        if (state.isOf(Blocks.LEVER)) {
            var tangent = turn.transformDirection(state.get(Properties.HORIZONTAL_FACING));
            var normal = switch (state.get(Properties.BLOCK_FACE)) {
                case FLOOR -> turn.transformedY;
                case CEILING -> turn.transformedY.getOpposite();
                case WALL -> tangent;
            };
            var face = normal==Direction.UP ? BlockFace.FLOOR : normal==Direction.DOWN ? BlockFace.CEILING : BlockFace.WALL;
            return state.with(Properties.BLOCK_FACE,face).with(Properties.HORIZONTAL_FACING,
                    face==BlockFace.WALL ? normal : tangent.getAxis().isHorizontal() ? tangent : turn.transformedY);
        }
        if (turn.transformedY==Direction.UP) {
            // Vanilla handles connective masks (fences, walls and panes) and the
            // facing of horizontal mechanisms. East goes to south clockwise.
            return state.rotate(switch (turn.transformedX) {
                case SOUTH -> BlockRotation.CLOCKWISE_90;
                case WEST -> BlockRotation.CLOCKWISE_180;
                case NORTH -> BlockRotation.COUNTERCLOCKWISE_90;
                default -> BlockRotation.NONE;
            });
        }
        if (state.contains(Properties.SLAB_TYPE)) {
            if (state.get(Properties.SLAB_TYPE)==SlabType.DOUBLE) return state;
            if (turn.transformedY!=Direction.DOWN) throw new IllegalArgumentException("Vertical slab has no world state");
            return state.with(Properties.SLAB_TYPE,state.get(Properties.SLAB_TYPE)==SlabType.TOP?SlabType.BOTTOM:SlabType.TOP);
        }
        boolean door=BodyLocalDoors.supports(state), hatch=BodyLocalHatches.supports(state);
        boolean stairs=state.getBlock() instanceof net.minecraft.block.StairsBlock;
        if (door || hatch || stairs) {
            if (turn.transformedY!=Direction.DOWN)
                throw new IllegalArgumentException("Align the local up axis before landing this mechanism");
            var next=state.with(Properties.HORIZONTAL_FACING,turn.transformDirection(state.get(Properties.HORIZONTAL_FACING)));
            // Turning local up over also reverses left and right in the floor plane.
            if (door) return next.cycle(Properties.DOUBLE_BLOCK_HALF).cycle(Properties.DOOR_HINGE);
            next=next.cycle(Properties.BLOCK_HALF);
            if (!stairs) return next;
            return next.with(Properties.STAIR_SHAPE, switch (state.get(Properties.STAIR_SHAPE)) {
                case INNER_LEFT -> StairShape.INNER_RIGHT;
                case INNER_RIGHT -> StairShape.INNER_LEFT;
                case OUTER_LEFT -> StairShape.OUTER_RIGHT;
                case OUTER_RIGHT -> StairShape.OUTER_LEFT;
                case STRAIGHT -> StairShape.STRAIGHT;
            });
        }
        if (state.contains(Properties.HORIZONTAL_FACING) || StructuralMaterials.authoredPartial(state))
            throw new IllegalArgumentException("This block requires an upright landing");
        return state;
    }

    // A signed permutation maps each quarter-cell centre to another centre exactly.
    // Cache its one-bit images so a large landing does not allocate per microvoxel.
    private static final long[][] ROTATIONS = rotations();
    private static long[][] rotations() {
        var turns = ImmPtlAARotation.values();
        var result = new long[turns.length][64];
        for (var turn : turns) {
            for (int i=0; i<64; i++) {
                var p = turn.transform(new BlockPos(2*(i&3)-3, 2*(i>>4)-3, 2*((i>>2)&3)-3));
                result[turn.ordinal()][i] = 1L << MicroGrid.index((p.getX()+3)/2, (p.getY()+3)/2, (p.getZ()+3)/2);
            }
        }
        return result;
    }

    static CellSnapshot rotate(CellSnapshot cut, ImmPtlAARotation turn) {
        if (turn == ImmPtlAARotation.IDENTITY) return cut;
        long[] bits = ROTATIONS[turn.ordinal()];
        long mask = 0;
        for (long left = cut.mask(); left != 0; left &= left-1) mask |= bits[Long.numberOfTrailingZeros(left)];
        return new CellSnapshot(mask, cut.revision(), cut.lastOperation());
    }

    // The carrier is the same for every carved material. Preserve the palette state
    // through the entire transfer, including the compare-before-clear rollback.
    private record Destination(BlockPos pos, BlockState material, CellSnapshot cut) {
        BlockState state() {
            return cut == null ? material : ModWorldBlocks.CARVED.getDefaultState();
        }

        boolean write(ServerWorld world) {
            return cut == null ? world.setBlockState(pos, material, Block.FORCE_STATE)
                    : CarvedBlock.restoreRigid(world, pos, material, cut);
        }

        boolean matches(ServerWorld world, WorldAccess access) {
            if (access.readIfLoaded(pos).filter(state()::equals).isEmpty()) return false;
            return cut == null || world.getBlockEntity(pos) instanceof CarvedBlockEntity piece
                    && BlockBodyEntity.supportsCarved(piece) && material.equals(piece.source())
                    && cut.equals(piece.geometry());
        }
    }

    // Loose grains settle under gravity once placed. Keep their canonical
    // support footprint, material and receipt even when carried upside down.
    // Unmarked carved masonry still uses its exact authored rotation.
    private static Destination landingDestination(BlockBodyEntity body, Grid grid, BlockBodyEntity.Cell cell) {
        if (body.cells().size() == 1 && cell.cut() != null && intactPile(body,cell.cut().mask()))
            return new Destination(grid.at(cell.pos()),cell.state(),cell.cut());
        return grid.destination(cell);
    }

    /** Extra rules for an empty-hand placement. Ordinary release always keeps the moving actor. */
    static boolean maySetDown(ServerPlayerEntity player, BlockBodyEntity body) {
        if (!FragmentCarry.candidate(body)) return false;
        var grid = Grid.nearest(body);
        var world = player.getServerWorld();
        double reach = Math.min(6, player.getBlockInteractionRange());
        var placements = new ArrayList<Destination>();
        for (var cell : body.cells()) {
            if (body.materialDamage(cell.pos())!=0) return false;
            // A whole rigid block may be stacked just like a carved one. Never
            // replace a plant, fluid, active machine or moving joint with a cube.
            if (cell.cut()==null && (StructuralMaterials.stemFamily(cell.state())!=null
                    || BlastStructuralCollapse.partialMaterial(cell.state())
                    || !cell.state().isFullCube(net.minecraft.world.EmptyBlockView.INSTANCE,BlockPos.ORIGIN)))
                return false;
            Destination target;
            try { target = landingDestination(body,grid,cell); }
            catch (IllegalArgumentException cannotTurn) { return false; }
            var pos = target.pos();
            if (player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > reach*reach
                    || !WorldEditSafety.mayChange(world, pos, player)
                    || !world.getBlockState(pos).isAir()
                    || !BodySpatialIndex.otherEntities(world, body, new Box(pos).contract(1e-6),
                            entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) return false;
            // Two islands sharing a grid cell cannot carry each other across a void.
            for (var island : BodyCutTopology.islands(target.cut()))
                placements.add(island==target.cut() ? target : new Destination(pos,target.material(),island));
        }
        // Require a real path from every snapped piece to a supported cell.
        // Check the rotated masks, not the old body envelope.
        var connected = new java.util.ArrayDeque<Destination>();
        placements.removeIf(target -> {
            if (!supportAt(world,target)) return false;
            connected.add(target);
            return true;
        });
        var contacts = new BlastStructuralCollapse.Contacts();
        while (!connected.isEmpty() && !placements.isEmpty()) {
            var a = connected.removeFirst();
            for (var it=placements.iterator(); it.hasNext();) {
                var b=it.next();
                var offset=b.pos().subtract(a.pos());
                if (Math.abs(offset.getX())+Math.abs(offset.getY())+Math.abs(offset.getZ())!=1
                        || !contacts.touching(a.material(),a.cut(),b.material(),b.cut(),
                                offset.getX(),offset.getY(),offset.getZ())) continue;
                connected.add(b);
                it.remove();
            }
        }
        return placements.isEmpty();
    }

    private static boolean supportAt(ServerWorld world, Destination target) {
        var pos = target.pos();
        // Do not create a floating anchor even when the snapped cell is above solid terrain.
        // Both pieces must meet at the same part of the horizontal boundary.
        var below = pos.down();
        if (world.isOutOfHeightLimit(below) || !WorldEditSafety.neighbourhoodLoaded(world, below)) return false;
        long mask = target.cut()==null ? MicroGrid.FULL : target.cut().mask();
        var substrate = world.getBlockState(below);
        if (substrate.isAir()) return false;
        if (substrate.getBlock() instanceof CarvedBlock) {
            if (!(world.getBlockEntity(below) instanceof CarvedBlockEntity piece)
                    || piece.getCachedState() != substrate || piece.isRemoved() || piece.thermalReadOnly()) return false;
            if (BlastStructuralCollapse.Contacts.rigidSupport(piece)) {
                return MasonryContact.bonded(mask, piece.mask(), 0, -1, 0,
                        CarvedBlock.materialProfile(target.material()), target.material().isOf(piece.source().getBlock()));
            }
        }
        // An exposed terrain edge is rounded down. Snapping a rigid neighbour pins its
        // shared vertices. Evaluate that joint just as the support graph will after placement.
        if (substrate.getBlock() instanceof OrganicBlock || NaturalGeometry.usesLiveShape(substrate, world)
                && !substrate.isIn(net.minecraft.registry.tag.BlockTags.LOGS)
                && !substrate.isIn(net.minecraft.registry.tag.BlockTags.LEAVES)) {
            return new BlastStructuralCollapse.Contacts().touching(target.material(),
                    target.cut(), substrate, null, 0, -1, 0);
        }
        var support = substrate.getCollisionShape(world, below);
        return supported(mask, support.getBoundingBoxes(),
                CarvedBlock.materialProfile(target.material()),
                target.material().isOf(OrganicMaterials.materialSource(substrate).getBlock()));
    }

    /** Compare the bottom of the rotated fragment with the actual support footprint. */
    static boolean supported(long mask, List<Box> boxes, boolean sameMaterial) {
        return supported(mask, boxes, RigidMaterial.MASONRY, sameMaterial);
    }

    static boolean supported(long mask, List<Box> boxes, RigidMaterial material, boolean sameMaterial) {
        int face = MasonryContact.face(mask, 0, -1, 0);
        if (face == 0) return false;
        double area = 0, footprint = 0;
        for (var box : boxes) {
            if (Math.abs(box.maxY - 1) > 1e-6) continue;
            footprint += Math.max(0, Math.min(1, box.maxX) - Math.max(0, box.minX))
                    * Math.max(0, Math.min(1, box.maxZ) - Math.max(0, box.minZ));
            area += MasonryContact.clipped(face, box.minX, box.minZ, box.maxX, box.maxZ);
        }
        return MasonryContact.holds(area, footprint, material, sameMaterial);
    }


    // 40–55 consecutive ground contacts. Stagger neighbours after a simultaneous
    // collapse; denied admissions keep their bodies and retry on the next tick.
    static final int REST_TICKS = 55;
    private static final java.util.Map<ServerWorld, Budget> BUDGETS = new java.util.WeakHashMap<>();
    private static final class Budget {
        long tick;
        int used;
        boolean claim(long now) {
            if (tick != now) {
                tick = now;
                used = 0;
            }
            if (used >= DrmdServerConfig.rubbleBudget) return false;
            used++;
            return true;
        }
    }

    // A heap may absorb several small shards before it falls. Remember its origin
    // through entity saves without mistaking a matching authored slab for a heap.
    // New assemblies start at revision zero. Any local edit invalidates the exception.
    private static final String LOOSE_PILE = com.terminaldetector.drmd.world.micro.RubbleRecovery.MOVING_TAG;
    static void markLoosePile(BlockBodyEntity body) {
        body.addCommandTag(LOOSE_PILE);
    }

    private static boolean intactPile(BlockBodyEntity body, long mask) {
        return RubblePile.canRelocate(mask, body.shapeRevision(), body.getCommandTags().contains(LOOSE_PILE));
    }

    static int restTicks(BlockBodyEntity body, int previous, boolean support) {
        if (!support || !body.physicsGravity() || body.cells().size() != 1 || DrmdServerConfig.rubbleBudget == 0)
            return 0;
        var piece = body.cells().getFirst();
        if (piece.cut() == null || (Long.bitCount(piece.cut().mask()) > RubblePile.MAX_FRAGMENT
                && !intactPile(body, piece.cut().mask()))
                || body.physics().linearVelocity().lengthSquared() > .0064
                || body.physics().angularVelocity().lengthSquared() > .0144
                || FragmentCarry.held(body.getUuid())) return 0;
        if (previous == 0) return 1 + (body.getId() & 15);
        if (previous < REST_TICKS - 1) return previous + 1;
        var world = (ServerWorld) body.getWorld();
        if (!PhysicsProfileState.expanded(world) || !FragmentCarry.candidate(body)
                || body.materialDamage(piece.pos()) != 0 || GravyPhysics.held(body.getUuid())
                || BodyJointRegistry.get(world).containsBody(body.getUuid())) return 0;
        // Do not replace a player's mining target halfway through a slow
        // harvest. This postpones ownership transfer only, never motion.
        if (BodyBlockInteraction.mining(body,world)) return REST_TICKS - 1;
        return BUDGETS.computeIfAbsent(world, ignored -> new Budget()).claim(world.getTime())
                ? REST_TICKS : REST_TICKS - 1;
    }

    /** Automatic settlement under BlockBodyEntity's material guard. Unlike explicit
     * disassembly, small loose pieces compact into a floor-supported heap. */
    static void settle(BlockBodyEntity body, ServerWorld world) {
        if (world.restoringBlockSnapshots || BodySpatialIndex.find(world, body.getId()).orElse(null) != body) return;
        for (var player : world.getPlayers()) {
            var state = BoardingSystem.state(player);
            if (state != null && (state.support() == body.getId() || state.gravityOwner() == body.getId())) return;
        }
        var cell = body.cells().getFirst();
        var incoming = cell.cut();
        var p = BlockPos.ofFloored(body.physicsCentre());
        if (!mayDeposit(world, p)) return;
        // A rounded crest may sit below the top of its palette block. A thin shard's
        // centre then lies in the substrate. Occupy only the cell above it, and still
        // require actual upward contact with this substrate before publishing.
        var ground = world.getBlockState(p);
        if (!(ground.getBlock() instanceof CarvedBlock) && (ground.getBlock() instanceof OrganicBlock
                || NaturalGeometry.usesLiveShape(ground, world))) {
            p = p.up();
            if (!mayDeposit(world,p)) return;
        }
        // The centre of a piece resting on the crest can be in the air cell above it.
        if (world.getBlockState(p).isAir() && mayDeposit(world, p.down())
                && world.getBlockEntity(p.down()) instanceof CarvedBlockEntity below && below.rubble())
            p = p.down();

        var existing = world.getBlockState(p);
        CarvedBlockEntity pile = null;
        if (!existing.isAir()) {
            if (!(existing.getBlock() instanceof CarvedBlock)
                    || !(world.getBlockEntity(p) instanceof CarvedBlockEntity found)
                    || found.getCachedState() != existing || !found.rubble() || found.source() != cell.state()) return;
            pile = found;
        }

        var before = pile == null ? incoming : pile.geometry();
        // Moving an intact heap into free space is not a new append. The existing
        // limits on ordinary pieces and on merging into occupied cells stay in force.
        long combined = pile == null && intactPile(body, incoming.mask())
                ? incoming.mask() : RubblePile.combine(pile == null ? 0 : before.mask(), incoming.mask());
        if (combined == 0 || before.revision() >= Long.MAX_VALUE - 1) return;
        var target = new Destination(p, cell.state(), before.replace(combined));
        if (!supportAt(world, target) || !restingOn(world, body, pile == null ? p.down() : p)
                || !BodySpatialIndex.otherEntities(world, body,
                new Box(p).contract(1e-6), entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) return;

        if (pile != null) {
            if (!pile.appendRubble(world, before, cell.state(), incoming.mask())) return;
            body.discard();
            SupportLossQueue.carved(world, p);
            world.updateListeners(p, existing, existing, Block.NOTIFY_ALL);
            world.updateNeighbors(p, existing.getBlock());
            world.getChunkManager().markForUpdate(p);
            SurfaceIngest.onCarvedChanged(world, p);
            return;
        }
        try {
            place(body, world, WorldAccess.of(world), List.of(target), true);
        } catch (IllegalStateException refused) {
            // A machine changed the destination. Only an intact rollback is recoverable.
            if (body.isRemoved() || refused.getSuppressed().length != 0) throw refused;
        }
    }

    // The solver can roll a flat shard back over a narrow support with no hull
    // corner in contact. Confirm support at the accepted pose, excluding walls.
    private static boolean restingOn(ServerWorld world, BlockBodyEntity body, BlockPos floor) {
        var query = body.collisionQuery();
        for (var box : world.getBlockState(floor).getCollisionShape(world, floor).getBoundingBoxes()) {
            var b = box.offset(floor);
            var obstacle = OrientedBox.axisAligned(new BodyBounds(
                    new Vec3(b.minX, b.minY, b.minZ), new Vec3(b.maxX, b.maxY, b.maxZ)));
            // One tick of free fall from rest is just under .025 blocks.
            for (var hit : query.contacts(obstacle, .03)) if (hit.normal().y() < -.7) return true;
        }
        return false;
    }

    private static boolean mayDeposit(ServerWorld world, BlockPos at) {
        return WorldEditSafety.mayChange(world, at, null) && WorldEditSafety.permitsNaturalDebris(world, at);
    }

    /** Called only while BlockBodyEntity holds its material transfer guard. */
    static void land(BlockBodyEntity body, ServerWorld world) {
        var access = WorldAccess.of(world);
        var grid = Grid.nearest(body);
        var targets = new ArrayList<Destination>(body.cells().size());
        for (var cell : body.cells()) {
            var target = landingDestination(body,grid,cell);
            var p = target.pos();
            if (world.isOutOfHeightLimit(p) || !world.getWorldBorder().contains(p)
                    || access.readIfLoaded(p).filter(BlockState::isAir).isEmpty())
                throw new IllegalArgumentException("Landing obstructed at " + p);
            if ((BodyLocalDoors.supports(target.material()) || target.material().isOf(Blocks.LEVER))
                    && !WorldEditSafety.neighbourhoodLoaded(world, p))
                throw new IllegalArgumentException("Missing mechanism support at " + p);
            targets.add(target);
        }

        var first = targets.getFirst();
        boolean loose = targets.size()==1 && first.cut()!=null && intactPile(body,first.cut().mask());
        place(body, world, access, targets, loose);
    }

    private static void place(BlockBodyEntity body, ServerWorld world, WorldAccess access,
                              List<Destination> targets, boolean rubble) {
        int attempted = 0;
        try {
            for (var target : targets) {
                var p = target.pos();
                if (body.isRemoved() || access.readIfLoaded(p).filter(BlockState::isAir).isEmpty())
                    throw new IllegalStateException("Landing site changed at " + p);
                attempted++;
                if (!target.write(world)) throw new IllegalStateException("Landing failed at " + p);
                if (rubble && (!(world.getBlockEntity(p) instanceof CarvedBlockEntity piece)
                        || !piece.markRubble(world, target.cut())))
                    throw new IllegalStateException("Rubble owner changed at " + p);
            }
            if (body.isRemoved()) throw new IllegalStateException("Body removed during landing");
            for (var target : targets) {
                if (!target.matches(world, access))
                    throw new IllegalStateException("Landing changed before publication at " + target.pos());
                // Both halves and every real mounting face now exist, with neighbour
                // notifications still suppressed. A refused landing rolls back all cells.
                var state=target.material();
                if ((BodyLocalDoors.supports(state) || state.isOf(Blocks.LEVER))
                        && !state.canPlaceAt(world,target.pos()))
                    throw new IllegalArgumentException("Unsupported landing mechanism at " + target.pos());
            }
        } catch (RuntimeException failure) {
            // Never clear a replacement placed by a machine during a landing callback.
            for (int i=attempted-1; i>=0; i--) {
                var target = targets.get(i);
                var p = target.pos();
                try {
                    if (access.readIfLoaded(p).filter(BlockState::isAir).isPresent()) continue;
                    if (!target.matches(world, access)
                            || !world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.FORCE_STATE)
                            || access.readIfLoaded(p).filter(BlockState::isAir).isEmpty())
                        failure.addSuppressed(new IllegalStateException("Landing rollback blocked at " + p));
                } catch (RuntimeException rollback) {
                    failure.addSuppressed(rollback);
                }
            }
            throw failure;
        }
        body.discard();
        for (var target : targets) {
            var p = target.pos();
            world.updateListeners(p, Blocks.AIR.getDefaultState(), target.state(), Block.NOTIFY_ALL);
            world.updateNeighbors(p, target.state().getBlock());
            world.getChunkManager().markForUpdate(p);
            SurfaceIngest.onGroundChanged(world, p);
        }
    }
}
