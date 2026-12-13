package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.hyrender.core.BoreStroke;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Rounds a carved tunnel's boundary at quarter-cell precision instead of leaving it a whole-block
 * silhouette — first for a fixed vertical shaft, then for however a player or machine actually digs
 * one ({@link #carveCapsule}, behind {@code WeaponFx.drillTunnel}: the tunnel drill rig and the
 * engineer's own boring tool both go through it).
 *
 * <p>A circle rasterized by testing whole blocks (a Descent shaft's own carve does exactly this —
 * {@code dx*dx+dz*dz <= r*r} at integer offsets) has no notion of a block being partly in and partly
 * out: every boundary block is either fully air or fully left solid, so the "circle" is really an
 * octagon-ish blob whose corners are a whole block wide. At {@code WorldLevels.SHAFT_RADIUS} = 3 that
 * corner is a third of the tunnel's own radius — big enough that a 6DoF ship reads it as a snag, not
 * a curve. This carves those corners at {@link MicroGrid}'s quarter-cell resolution, the same
 * granularity {@code BlockDamage} already uses for combat, and through the same block —
 * {@link CarvedBlock} — rather than a second, parallel one: this mod's own microblock doc already
 * frames a carved corner and a shot-off corner as one operation on one representation, and a
 * generation- or tool-authored one is no different from a combat-authored one once it exists.
 *
 * <p>Only the boundary is ever touched this way. Cells a true shape still fully contains are left to
 * whichever fast path already clears whole blocks ({@code cutDescentShaft}'s own loop, or the plain
 * {@code breakBlock} call in {@link #carveCapsule} for a block the capsule swallows entirely) —
 * {@link CarvedBlock} only appears where a block is genuinely partial. Both rendering paths
 * and collision read the same quarter-cell occupancy.
 */
public final class TunnelCarving {
	private TunnelCarving() {}

	/**
	 * Chamfer the boundary of a vertical cylindrical tunnel already carved to whole-block precision.
	 *
	 * @param centerX  tunnel axis X
	 * @param centerZ  tunnel axis Z
	 * @param radius   the same radius the whole-block pass carved to
	 * @param y0       one end of the tunnel's Y range (either order)
	 * @param y1       the other end
	 * @return blocks turned into {@link CarvedBlock}s
	 */
	public static int carveBoundaryRing(ServerWorld world, int centerX, int centerZ, double radius, int y0, int y1) {
		if(!com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world)
			||!Double.isFinite(radius)||radius<=0)return 0;
		int yLo = Math.min(y0, y1);
		int yHi = Math.max(y0, y1);
		int outer = (int) Math.ceil(radius) + 1;
		int written = 0;
		BlockPos.Mutable pos = new BlockPos.Mutable();

		for (int dx = -outer; dx <= outer; dx++) {
			for (int dz = -outer; dz <= outer; dz++) {
				// The pattern is a pure function of (dx, dz) — the tunnel is a vertical cylinder, so
				// every Y level wants the identical mask. Computed once per column, not once per block.
				long mask = circleMask(dx, dz, radius);
				if (mask == MicroGrid.FULL || mask == MicroGrid.EMPTY) continue;

				int x = centerX + dx;
				int z = centerZ + dz;
				for (int y = yLo; y <= yHi; y++) {
					pos.set(x, y, z);
					if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,pos,null))continue;
					BlockState state = com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(pos).orElse(null);
					if (state==null || state.isAir()) continue;
					if (CarvedBlock.replace(world, pos, state, mask) != null) written++;
				}
			}
		}
		return written;
	}

	/** Which of a boundary block's 64 cells a true circle of this radius still covers, from its centre. */
	private static long circleMask(int dx, int dz, double radius) {
		double r2 = radius * radius;
		return MicroGrid.build((cx, cy, cz) -> {
			double wx = dx + (cx + 0.5) * MicroGrid.CELL_SIZE;
			double wz = dz + (cz + 0.5) * MicroGrid.CELL_SIZE;
			return wx * wx + wz * wz > r2; // kept solid: outside the true circle
		});
	}

	/**
	 * Carve the capsule (a sphere of {@code radius} swept along the segment {@code segStart}→
	 * {@code segEnd}) that a drill bore actually cuts — {@code WeaponFx.drillTunnel}'s previous
	 * shape was the same union of spheres, just tested per whole block instead of per quarter-cell.
	 *
	 * <p>Unlike the vertical shaft, a drill's axis is not fixed to one plane — the engineer's own
	 * tool fires along the player's full look vector, pitch included — so this cannot reduce to a
	 * 2D circle the way {@link #carveBoundaryRing} does; every candidate block is measured against
	 * the segment directly (point-to-segment distance, clamped to the segment's own ends, which is
	 * exactly what makes the swept-sphere shape a capsule and not an infinite cylinder).
	 *
	 * <p>Three outcomes per block, cheapest test first: outside the capsule even at its nearest
	 * corner (skip), inside it even at its farthest corner (the existing fast path — a plain
	 * {@code breakBlock}, so drops, XP and hardness feel exactly as they did before this), or neither
	 * (quarter-cell mask via {@link CarvedBlock}, same as the shaft boundary).
	 *
	 * @return blocks removed or carved, matching what the caller's own "N blocks bored" count meant before
	 */
	public static int carveCapsule(ServerWorld world, Vec3d segStart, Vec3d segEnd, double radius,
									LivingEntity breaker) {
        return carveCapsule(world,segStart,segEnd,radius,breaker,false);
    }
    public static int carveCapsule(ServerWorld world, Vec3d segStart, Vec3d segEnd, double radius,
            LivingEntity breaker,boolean compactDrops) {
        if(!com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world)
                ||!Double.isFinite(segStart.lengthSquared()) || !Double.isFinite(segEnd.lengthSquared())
                || Math.abs(segStart.x)>30_999_970 || Math.abs(segStart.y)>30_999_970 || Math.abs(segStart.z)>30_999_970
                || !Double.isFinite(radius) || radius<=0 || radius>4 || segStart.squaredDistanceTo(segEnd)>144)return 0;
        var stroke = new BoreStroke(point(segStart),point(segEnd),radius,null);
        return work(world,breaker,segStart,stroke,compactDrops,new Budget());
    }

    private static BoreStroke.Point point(Vec3d p) { return new BoreStroke.Point(p.x,p.y,p.z); }
    private static final class Budget {
        int writes, reads, scans;
        boolean available() { return writes < 128 && reads < 512 && scans < 4096; }
    }
    private static final class Active {
        final Map<UUID,Contact> contacts = new HashMap<>();
        long tick = Long.MIN_VALUE;
        Budget budget;
        void start(long now) {
            if (tick == now) return;
            tick = now;
            budget = new Budget();
            contacts.values().removeIf(c -> now < c.tick || now-c.tick > 5);
        }
    }
    private record Contact(long tick,int epoch,Vec3d face,Vec3d axis,double radius,double depth,BoreStroke stroke) {}
    private static final Map<ServerWorld,Active> ACTIVE = new WeakHashMap<>();

    public record Pulse(int changes, Vec3d surface, boolean pending) {}

    public static void stop(ServerWorld world, LivingEntity user) {
        var active = ACTIVE.get(world);
        if (active != null) active.contacts.remove(user.getUuid());
    }

    /** Keep exactly one bounded cursor per active operator, only while the tool remains on target.
     * An already opened centre can expose a wall behind a still-unfinished rim. Finish the rim
     * before admitting that next contact. Never hold the world, a chunk or an entity in the cursor. */
    public static Pulse held(ServerWorld world,PlayerEntity user,Vec3d eye,Vec3d axis,BlockHitResult hit,
                             double radius,double depth) {
        Vec3d face = hit.getPos();
        if (!world.getServer().isOnThread() || user.getWorld()!=world || !user.isAlive() || user.isSpectator()
                || !user.getAbilities().allowModifyWorld || !(radius > 0 && radius <= 4 && depth > 0 && depth <= 12)
                || !(Math.abs(axis.lengthSquared()-1)<1e-6) || !Double.isFinite(face.squaredDistanceTo(eye)))
            return new Pulse(0,face,false);
        var active = ACTIVE.computeIfAbsent(world,w -> new Active());
        long now = world.getTime();
        active.start(now);
        var id = user.getUuid();
        int epoch = com.terminaldetector.drmd.DescentPlayerData.get(user).portalEpoch();
        var prev = active.contacts.get(id);
        if (prev != null && (prev.epoch!=epoch || prev.radius!=radius || prev.depth!=depth
                || prev.axis.dotProduct(axis)<.965)) prev = null;
        // A duplicate use in the same tick still points at the block the first
        // pulse just removed. It must neither reset the cursor nor charge a second pulse.
        if (prev != null && prev.tick == now) return new Pulse(0,prev.face,!prev.stroke.complete());
        if (prev == null && !active.contacts.containsKey(id) && active.contacts.size()>=32)
            return new Pulse(0,face,false);
        boolean hitBlock = hit.getType()==HitResult.Type.BLOCK;
        if (hitBlock && !canBore(world,hit.getBlockPos(),user)) {
            active.contacts.remove(id);
            return new Pulse(0,face,false);
        }
        BoreStroke stroke = null;
        if (prev!=null && !prev.stroke.complete()) {
            var toFace = prev.face.subtract(eye);
            double t = toFace.dotProduct(axis);
            if (t>=0 && t<=face.distanceTo(eye)+.05 && toFace.crossProduct(axis).lengthSquared()<radius*radius/4) {
                stroke=prev.stroke;
                face=prev.face;
                axis=prev.axis;
            }
        }
        if (stroke==null && !hitBlock) {
            active.contacts.remove(id);
            return new Pulse(0,face,false);
        }
        var start=face.add(axis.multiply(.5));
        if (stroke==null) stroke=new BoreStroke(point(start),point(start.add(axis.multiply(depth))),radius,
                prev==null ? null : prev.stroke);
        int changes=work(world,user,start,stroke,true,active.budget);
        active.contacts.put(id,new Contact(now,epoch,face,axis,radius,depth,stroke));
        return new Pulse(changes,face,!stroke.complete());
    }

    private static int work(ServerWorld world,LivingEntity user,Vec3d start,BoreStroke stroke,
                            boolean compactDrops,Budget budget) {
        int initial=budget.writes;
        var pos=new BlockPos.Mutable();
        try (var drops=compactDrops ? new com.terminaldetector.drmd.world.engineer.HeavyDrillDrops(world,user,start) : null) {
            while (!stroke.complete() && budget.available()) {
                pos.set(stroke.coordinate(0),stroke.coordinate(1),stroke.coordinate(2));
                stroke.advance();
                budget.scans++;
                long keep=stroke.keep(pos.getX(),pos.getY(),pos.getZ());
                if (keep==MicroGrid.FULL) continue;
                budget.reads++;
                if (!canBore(world,pos,user)) continue;
                var existing=world.getBlockEntity(pos) instanceof CarvedBlockEntity c ? c : null;
                long current=existing==null ? MicroGrid.FULL : existing.mask();
                long next=current & keep;
                if (current==next) continue;
                boolean changed;
                if (next==MicroGrid.EMPTY) {
                    changed=drops==null ? world.breakBlock(pos.toImmutable(),true,user) : drops.breakBlock(pos.toImmutable());
                } else if (existing!=null) {
                    var before=existing.geometry();
                    changed=existing.submit(existing.address(),before,new EditRequest(
                            before.nextOperation(),before.revision(),current & ~next,0));
                } else {
                    changed=CarvedBlock.replace(world,pos,world.getBlockState(pos),next)!=null;
                }
                if (changed) budget.writes++;
            }
        }
        return budget.writes-initial;
    }

	/** A loaded, editable solid that can participate in the same capsule as the initial hit. */
	public static boolean canBore(ServerWorld world, BlockPos pos, LivingEntity breaker) {
		if (!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world, pos, breaker)) return false;
		BlockState state = com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(pos).orElse(null);
		if (state == null || state.isAir() || !state.getFluidState().isEmpty()) return false;
		var entity = world.getBlockEntity(pos);
		if (entity != null) {
			if (!(entity instanceof CarvedBlockEntity carved) || carved.thermalReadOnly()) return false;
			state = carved.source();
		}
		float hardness = state.getHardness(world, pos);
		return Float.isFinite(hardness) && hardness >= 0 && hardness < 50 && !state.isOf(Blocks.BEDROCK);
	}

}
