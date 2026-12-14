package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import com.terminaldetector.drmd.hyrender.core.FractureVolume;
import net.minecraft.state.property.Properties;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Blocks that come apart in stages instead of all at once.
 *
 * <p>Where a hit meets the world. The shape lives in {@link MicroGrid}, what is left of each block
 * lives in {@link MicroStore}, and this is the part that knows about hardness, particles, sound and
 * when a block finally stops existing.
 *
 * <p>Progress uses the crack overlay together with the carved block's quarter-cell geometry and
 * collision shape. The block entity is authoritative for the remaining mask.
 */
public final class BlockDamage {
	/** Damage that removes a cell's worth of an ordinary block. */
	private static final float DAMAGE_PER_CELL = 4f;

	/** Hardness above which a block barely notices small arms. */
	private static final float TOUGH = 6f;

	private BlockDamage() {}

	/**
	 * Put damage into a block at the exact point something hit it.
	 *
	 * @param impact where the hit landed, in world coordinates — its fractional part is where in the
	 *               block the crater goes, which is why the same wall chews through from the side
	 *               you are shooting
	 * @return true when the block was destroyed by this hit
	 */
	public static boolean hit(ServerWorld world, BlockPos pos, Vec3d impact, float damage) {
		return damage(world, pos, impact, null, damage) == HitResult.DESTROYED;
	}

	/** One continuous cut shared by all blocks along the contact. Returns whether this block changed. */
	public static boolean carveSurfaceStroke(ServerWorld world, BlockPos pos, Vec3d start, Vec3d end, float damage) {
		return damage(world, pos, start, end, damage) != HitResult.UNCHANGED;
	}

	private enum HitResult { UNCHANGED, CARVED, DESTROYED }

	private static HitResult damage(ServerWorld world, BlockPos pos, Vec3d impact, Vec3d strokeEnd, float damage) {
		if (!Float.isFinite(damage) || damage <= 0 || !CubicAvailability.onWorldThread(world)
				|| !com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world)) return HitResult.UNCHANGED;
		var loaded = loadedState(world,pos);
		if (loaded.isEmpty()) return HitResult.UNCHANGED;
		BlockState state = loaded.get();
		if (state.isAir() || !isDamageable(world, pos, state)) return HitResult.UNCHANGED;

		var carved = world.getBlockEntity(pos) instanceof CarvedBlockEntity existing ? existing : null;
		if (carved != null && carved.thermalReadOnly()) return HitResult.UNCHANGED;
		long before = carved != null ? carved.mask() : MicroGrid.FULL;
		var material = sourceOf(world,pos,state);
		double radius = radiusFor(material, world, pos, damage);
		if (radius <= 0) return HitResult.UNCHANGED;

		long after;
		if (strokeEnd == null) {
            after = chip(before, material, impact.x-pos.getX(), impact.y-pos.getY(), impact.z-pos.getZ(), radius, true);
		} else {
			after = before & ~MicroGrid.build((x,y,z) -> ThermalBore.distanceTo(
					pos.getX() + (x+.5) * MicroGrid.CELL_SIZE, pos.getY() + (y+.5) * MicroGrid.CELL_SIZE,
					pos.getZ() + (z+.5) * MicroGrid.CELL_SIZE, impact.x, impact.y, impact.z,
					strokeEnd.x, strokeEnd.y, strokeEnd.z) <= radius);
		}
		if (after == before) return HitResult.UNCHANGED;
		boolean loose = MasonryRubble.eligible(state,carved);

		if (MicroGrid.isEmpty(after)) {
            if (!world.breakBlock(pos, false)) return HitResult.UNCHANGED;
            world.setBlockBreakingInfo(breakerId(pos), pos, -1);
            FractureEffects.destroyed(world,pos,material);
            // A natural rock face keeps its vanilla loot while it still exists.
            // Here the final cut explicitly suppressed that loot, so its remaining
            // stone can safely become loose cobble instead.
            if (loose || MasonryRubble.rock(material,carved))
                MasonryRubble.release(world,pos,loose ? material : MasonryRubble.brokenRock(material),before,impact);
            com.terminaldetector.drmd.world.store.SurfaceIngest.onGroundChanged(world, pos);
            return HitResult.DESTROYED;
		}

		if (!applyShape(world, pos, state, after)) return HitResult.UNCHANGED;
		if (loose) MasonryRubble.release(world,pos,material,before & ~after,impact);
		return HitResult.CARVED;
	}

	/**
	 * Give the block the shape its mask describes.
	 *
	 * <p>The first hit swaps the ordinary block for a carved one that carries both the original state
	 * and the mask — that swap is what turns a hole from a texture into somewhere a ship can fly
	 * through. Later hits only update the mask it already has.
	 *
	 * <p>The crack overlay stays on top of it. The carved shape shows what is gone; the cracks show
	 * how close what is left is to going, which the shape alone does not say at a glance.
	 */
	private static boolean applyShape(ServerWorld world, BlockPos pos, BlockState state, long mask) {
		if (state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.CARVED)) {
			if (!(world.getBlockEntity(pos) instanceof CarvedBlockEntity carved)) return false;
            var before = carved.geometry();
            if (!carved.submit(new com.terminaldetector.drmd.hyrender.core.EditRequest(
                    before.nextOperation(), before.revision(), before.mask() & ~mask, 0))) return false;
		} else {
			if (CarvedBlock.replace(world, pos, state, mask) == null) return false;
		}
		world.setBlockBreakingInfo(breakerId(pos), pos, MicroGrid.crackStage(mask));
		return true;
	}

	/** The block this one used to be, for drops, sounds and particles. */
	private static BlockState sourceOf(ServerWorld world, BlockPos pos, BlockState state) {
		if (state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.CARVED)
				&& world.getBlockEntity(pos) instanceof CarvedBlockEntity carved) {
			return carved.source();
		}
		return com.terminaldetector.drmd.world.geometry.OrganicMaterials.materialSource(state);
	}

	/** Called only for vanilla-selected blast cells. Keep the centre's normal destruction/loot path. */
	public static boolean fractureExplosion(ServerWorld world, BlockPos pos, Vec3d centre, float power) {
		if (!Float.isFinite(power) || power <= 0) return false;
		var loaded = loadedState(world,pos);
		if (loaded.isEmpty()) return false;
		BlockState state = loaded.get();
		if (!isDamageable(world,pos,state)) return false;
		double distance = Vec3d.ofCenter(pos).distanceTo(centre);
		if (distance < power * .55) return false;
		float damage = (float)(power * 12 * Math.max(0, 1-distance/(power*2)));
		if (damage <= 0) return false;
		Vec3d toward = centre.subtract(Vec3d.ofCenter(pos)).normalize().multiply(.45);
		var carved = world.getBlockEntity(pos) instanceof CarvedBlockEntity c ? c : null;
		long before = carved == null ? MicroGrid.FULL : carved.mask();
		var material = sourceOf(world,pos,state);
		double radius = radiusFor(material,world,pos,damage);
		long after = chip(before,material,.5+toward.x,.5+toward.y,.5+toward.z,radius,false);
		if (after == before || MicroGrid.isEmpty(after)) return false;
		boolean loose = MasonryRubble.eligible(state,carved);
		if (!applyShape(world,pos,state,after)) return false;
		if (loose) MasonryRubble.release(world,pos,material,before & ~after,centre);
		return true;
	}

    /** A shared world-space sphere. The same landing cannot deepen a previously removed cell. */
    public static boolean meteorCut(ServerWorld world, BlockPos pos, Vec3d centre, int intensity) {
        if (!CubicAvailability.onWorldThread(world)
                || !com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world)
                || !WorldEditSafety.permitsNaturalDebris(world, pos)) return false;
        var state = loadedState(world, pos).orElse(null);
        if (state == null || state.isAir() || !state.getFluidState().isEmpty() || !isDamageable(world, pos, state))
            return false;
        var owner = world.getBlockEntity(pos) instanceof CarvedBlockEntity c ? c : null;
        if (owner != null && owner.thermal() != null) return false;
        var material = sourceOf(world, pos, state);
        if (!CarvedBlock.rigidMaterial(material)
                && !com.terminaldetector.drmd.world.geometry.NaturalGeometry.applies(material)) return false;
        float hardness = material.getHardness(world, pos);
        if (hardness < 0 || hardness > TOUGH) return false;
        double resistance = Math.max(.5, hardness * CarvedBlock.materialProfile(material).resistance());
        double radius = Math.min(1.48, (.85 + .2 * Math.clamp(intensity, 1, 3)) / Math.cbrt(resistance));
        long before = owner == null ? MicroGrid.FULL : owner.mask();
        long after = MicroGrid.carve(before, centre.x - pos.getX(), centre.y - pos.getY(), centre.z - pos.getZ(), radius);
        if (after == before) return false;
        if (!MicroGrid.isEmpty(after)) return applyShape(world, pos, state, after);
        boolean loose = MasonryRubble.eligible(state,owner);
        if (!world.breakBlock(pos, false)) return false;
        if (loose || MasonryRubble.rock(material,owner))
            MasonryRubble.release(world,pos,loose ? material : MasonryRubble.brokenRock(material),before,centre);
        world.setBlockBreakingInfo(breakerId(pos), pos, -1);
        com.terminaldetector.drmd.world.store.SurfaceIngest.onGroundChanged(world, pos);
        return true;
    }

	/** Spherical damage — an explosion, a reactor going up. */
	public static void blast(ServerWorld world, Vec3d centre, double radius, float damage) {
		if (!CubicAvailability.onWorldThread(world) || !Double.isFinite(radius) || radius <= 0
				|| !Float.isFinite(damage) || damage <= 0) return;
		int r = (int) Math.ceil(radius);
		BlockPos origin = BlockPos.ofFloored(centre);
		for (int dx = -r; dx <= r; dx++) {
			for (int dy = -r; dy <= r; dy++) {
				for (int dz = -r; dz <= r; dz++) {
					BlockPos pos = origin.add(dx, dy, dz);
					Vec3d cell = Vec3d.ofCenter(pos);
					double distance = cell.distanceTo(centre);
					if (distance > radius) continue;
					// Falls off with distance, so a blast hollows out a crater rather than a cube.
					float here = (float) (damage * (1.0 - distance / radius));
					hit(world, pos, cell, here);
				}
			}
		}
	}

	public static boolean isDamageable(ServerWorld world, BlockPos pos, BlockState state) {
		if (loadedState(world,pos).isEmpty()) return false;
		if (state.isOf(com.terminaldetector.drmd.entity.ModWorldBlocks.CARVED))
            return world.getBlockEntity(pos) instanceof CarvedBlockEntity c && !c.thermalReadOnly();
        if (state.getBlock() instanceof com.terminaldetector.drmd.world.geometry.OrganicBlock) return true;
		// Generic carving cannot preserve inventories, fluids or the geometry of partial blocks.
		if (world.getBlockEntity(pos) != null || !state.getFluidState().isEmpty()
				|| !state.isFullCube(world, pos) || state.isOf(net.minecraft.block.Blocks.TNT)) return false;
		if (state.getHardness(world, pos) < 0) return false;   // bedrock and friends
		return !state.isIn(BlockTags.WITHER_IMMUNE);
	}

	/** Shape callbacks and block entities may inspect neighbours; unknown Y is never observed air. */
	private static java.util.Optional<BlockState> loadedState(ServerWorld world, BlockPos pos) {
		if (!CubicAvailability.onWorldThread(world) || !world.getWorldBorder().contains(pos)
				|| !WorldEditSafety.neighbourhoodLoaded(world,pos)) return java.util.Optional.empty();
		return WorldAccess.of(world).readIfLoaded(pos);
	}

	/**
	 * How much of the block one hit takes out.
	 *
	 * <p>Scaled by hardness, so stone gives way slower than dirt and a reinforced wall slower still,
	 * and clamped so nothing short of a blast can swallow a whole block in one shot — the point of
	 * the ladder is that walls come apart visibly rather than blinking out.
	 */
	private static double radiusFor(BlockState material, ServerWorld world, BlockPos pos, float damage) {
		float hardness = Math.max(0.2f, material.getHardness(world, pos));
		double resistance = Math.min(hardness, TOUGH) * CarvedBlock.materialProfile(material).resistance();
		double cells = damage / (DAMAGE_PER_CELL * resistance);
		if (cells < 0.35) return 0;
		// A sphere of n cells has radius (3n / 4pi)^(1/3), in cells; convert to block fractions.
		double radiusCells = Math.cbrt(cells * 3.0 / (4.0 * Math.PI));
		return Math.min(0.75, Math.max(0.30, radiusCells * MicroGrid.CELL_SIZE * 2.0));
	}

    private static long chip(long mask,BlockState source,double x,double y,double z,double radius,boolean deepen) {
        var grain=source.contains(Properties.AXIS) ? switch(source.get(Properties.AXIS)) {
            case X -> FractureVolume.Grain.X;
            case Y -> FractureVolume.Grain.Y;
            case Z -> FractureVolume.Grain.Z;
        } : FractureVolume.Grain.X;
        return FractureVolume.chip(mask,CarvedBlock.materialProfile(source),grain,x,y,z,radius,deepen);
    }

	/**
	 * A stable id per position for the crack overlay.
	 *
	 * <p>Vanilla keys breaking progress by the entity doing the breaking, because normally a player
	 * is. Here the damage has no single owner, so the position stands in for one — two blocks then
	 * never share a progress slot and knock each other's cracks out.
	 */
	private static int breakerId(BlockPos pos) {
		// Negative, to stay clear of real entity ids.
		int mixed=pos.getX()*73856093 ^ pos.getY()*19349663 ^ pos.getZ()*83492791;
        return mixed | Integer.MIN_VALUE;
	}
}
