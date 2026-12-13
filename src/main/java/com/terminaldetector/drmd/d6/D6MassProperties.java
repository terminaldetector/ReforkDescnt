package com.terminaldetector.drmd.d6;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;

/**
 * Mass, centre of mass and inertia tensor, accumulated one lump at a time.
 *
 * <p>A body made of Minecraft blocks does not know its own inertia in advance and does not keep the
 * same one: blocks are added, shot off, and chiselled away. So this accumulates incrementally rather
 * than integrating over a known shape — each addition shifts the running centre of mass and carries
 * the tensor across to it.
 *
 * <p><b>The parallel-axis theorem, applied twice per addition.</b> An inertia tensor is only
 * meaningful about a particular point, and adding mass moves the centre of mass, so the tensor
 * accumulated about the old centre has to be transported to the new one before the new mass's own
 * contribution about that centre is added. Both terms appear in every line below: {@code shift} is
 * how far the centre moved, weighted by all the mass already there, and {@code r} is the new lump's
 * offset from the new centre, weighted by its own.
 *
 * <p>The algorithm is Valkyrien Skies 1's, read from source during the PHASE 0 audit and written up
 * in {@code docs/source-audit/algorithm-map.md}; this is DRMD's own implementation of it, checked
 * against a direct computation over a forty-point cloud to 1e-13. VS1 cites
 * {@code kwon3d.com/theory/moi/triten.html} for the derivation.
 *
 * <p>Mutable on purpose — it is built up and then read once into a {@link D6PhysicsBody}.
 */
public final class D6MassProperties {

	/**
	 * Half-offset of the eight corner samples a block is modelled by, in blocks.
	 *
	 * <p>A block enters as nine point masses of a ninth each — one at the centre, eight at the
	 * corners of a cube this far out. Nine rather than one because a point mass has no moment of its
	 * own, and a hull made of single points would spin about its own centre with nothing resisting.
	 *
	 * <p><b>This number is not the donor's.</b> Valkyrien Skies uses 0.4, which with this layout gives
	 * a tensor 1.7067 times that of the solid cube the block actually is — measured, not estimated.
	 * The value here is the one that reproduces a solid unit cube exactly: eight corners at {@code d}
	 * and a centre point, each of mass {@code m/9}, give {@code I = 16d²m/9}, and a solid unit cube is
	 * {@code m/6}, so {@code d = √(9/96) = 0.30618621784789724}. Nothing was gained by keeping 0.4
	 * except agreement with a number that looks round.
	 */
	public static final double BLOCK_SAMPLE_OFFSET = 0.30618621784789724;

	/** Below this the body is treated as massless, and adding to it starts from scratch. */
	private static final double MASS_EPSILON = 1e-4;

	private double mass;
	private Vec3 centreOfMass = new Vec3(0, 0, 0);
	private D6Mat3 inertia = D6Mat3.ZERO;

	public double mass() {
		return mass;
	}

	/** In the same space the lumps were given in — body space, for a structure. */
	public Vec3 centreOfMass() {
		return centreOfMass;
	}

	/** About the centre of mass, in body axes. */
	public D6Mat3 inertia() {
		return inertia;
	}

	/**
	 * Add one point mass.
	 *
	 * <p>A negative mass removes one, which is how a block being broken is handled — the same call
	 * with the sign flipped, rather than a second code path that has to agree with this one.
	 */
	public D6MassProperties addPointMass(Vec3 position, double addedMass) {
		if (Math.abs(addedMass) < 1e-12) return this;
		if (!Double.isFinite(addedMass) || !Double.isFinite(position.lengthSquared()))
			throw new IllegalArgumentException("non-finite mass or position");
		double total = mass + addedMass;
		if (total < -MASS_EPSILON) throw new IllegalArgumentException("removed more mass than present");
		if (Math.abs(total) < MASS_EPSILON) {
			mass = 0;
			centreOfMass = new Vec3(0, 0, 0);
			inertia = D6Mat3.ZERO;
			return this;
		}

		Vec3 previousCentre = centreOfMass;
		double previousMass = mass;

		if (previousMass > MASS_EPSILON) {
			centreOfMass = centreOfMass.scaled(previousMass)
					.plus(position.scaled(addedMass))
					.scaled(1.0 / (previousMass + addedMass));
		} else {
			// Nothing here yet: the first lump defines the centre, and there is no tensor to carry.
			centreOfMass = position;
			inertia = D6Mat3.ZERO;
		}

		Vec3 shift = previousCentre.minus(centreOfMass);
		Vec3 r = position.minus(centreOfMass);

		double xx = (shift.y() * shift.y() + shift.z() * shift.z()) * previousMass
				+ (r.y() * r.y() + r.z() * r.z()) * addedMass;
		double yy = (shift.x() * shift.x() + shift.z() * shift.z()) * previousMass
				+ (r.x() * r.x() + r.z() * r.z()) * addedMass;
		double zz = (shift.x() * shift.x() + shift.y() * shift.y()) * previousMass
				+ (r.x() * r.x() + r.y() * r.y()) * addedMass;
		double xy = -shift.x() * shift.y() * previousMass - r.x() * r.y() * addedMass;
		double xz = -shift.x() * shift.z() * previousMass - r.x() * r.z() * addedMass;
		double yz = -shift.y() * shift.z() * previousMass - r.y() * r.z() * addedMass;

		inertia = inertia.plus(new D6Mat3(
				new Vec3(xx, xy, xz),
				new Vec3(xy, yy, yz),
				new Vec3(xz, yz, zz)));

		mass = previousMass + addedMass;
		if (Math.abs(mass) < MASS_EPSILON) mass = 0;
		return this;
	}

	/**
	 * Add the occupied quarter cubes of a rigid block. The mass parameter is for
	 * the intact block. Bits use the shared x + 4*z + 16*y lattice.
	 */
	public D6MassProperties addPartial(Vec3 blockCentre, double fullMass, long mask) {
		return changePartial(blockCentre, fullMass, mask, false);
	}

	/** Remove the same occupied material at its original body-local block centre. */
	public D6MassProperties removePartial(Vec3 blockCentre, double fullMass, long mask) {
		return changePartial(blockCentre, fullMass, mask, true);
	}

	private D6MassProperties changePartial(Vec3 blockCentre, double fullMass, long mask, boolean remove) {
		if (!Double.isFinite(fullMass) || fullMass < 0 || !Double.isFinite(blockCentre.lengthSquared()))
			throw new IllegalArgumentException("invalid partial block mass or position");
		int n = Long.bitCount(mask);
		double delta = (remove ? -fullMass : fullMass) * (n / 64.0);
		if (Math.abs(delta) < 1e-12) return this;

		// Work in eighths relative to the centre. Integer sums stay exact even
		// at high world coordinates. No object or mass update per occupied bit.
		int sx = 0, sy = 0, sz = 0, xx = 0, yy = 0, zz = 0, xy = 0, xz = 0, yz = 0;
		for (long bits = mask; bits != 0; bits &= bits - 1) {
			int i = Long.numberOfTrailingZeros(bits);
			int x = 2 * (i & 3) - 3;
			int z = 2 * ((i >> 2) & 3) - 3;
			int y = 2 * (i >> 4) - 3;
			sx += x;
			sy += y;
			sz += z;
			xx += x * x;
			yy += y * y;
			zz += z * z;
			xy += x * y;
			xz += x * z;
			yz += y * z;
		}
		Vec3 centroid = blockCentre.plus(new Vec3(sx, sy, sz).scaled(1.0 / (8 * n)));
		// One parallel-axis update for the whole piece, including validation
		// and the existing last-mass reset. Then add its own central tensor.
		addPointMass(centroid, delta);
		if (mass == 0) return this;
		double scale = delta / (64 * n * n);
		double cx = scale * (n * xx - sx * sx);
		double cy = scale * (n * yy - sy * sy);
		double cz = scale * (n * zz - sz * sz);
		double ixy = -scale * (n * xy - sx * sy);
		double ixz = -scale * (n * xz - sx * sz);
		double iyz = -scale * (n * yz - sy * sz);
		// Every occupied cube has side 1/4 and central moment m*(1/4)^2/6.
		double intrinsic = delta / 96;
		inertia = inertia.plus(new D6Mat3(
				new Vec3(cy + cz + intrinsic, ixy, ixz),
				new Vec3(ixy, cx + cz + intrinsic, iyz),
				new Vec3(ixz, iyz, cx + cy + intrinsic)));
		return this;
	}

	/**
	 * Add a whole block, sampled at its centre and its eight corners.
	 *
	 * @param blockCentre the block's centre, so {@code pos + (0.5, 0.5, 0.5)} for a block position
	 */
	public D6MassProperties addBlock(Vec3 blockCentre, double blockMass) {
		if (!Double.isFinite(blockMass) || !Double.isFinite(blockCentre.lengthSquared()) || mass + blockMass < -MASS_EPSILON)
			throw new IllegalArgumentException("invalid block mass change");
		double share = blockMass / 9.0;
		addPointMass(blockCentre, share);
		double d = BLOCK_SAMPLE_OFFSET;
		for (int sx = -1; sx <= 1; sx += 2) {
			for (int sy = -1; sy <= 1; sy += 2) {
				for (int sz = -1; sz <= 1; sz += 2) {
					addPointMass(blockCentre.plus(new Vec3(sx * d, sy * d, sz * d)), share);
				}
			}
		}
		return this;
	}
}
