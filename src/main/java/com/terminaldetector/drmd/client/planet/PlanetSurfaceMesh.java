package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.planet.PlanetMap;
import com.terminaldetector.drmd.world.planet.OrbitalObjectGeometry;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceRelief;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * The distant world as a continuous heightfield, with the things built on it standing up
 * out of that field.
 *
 * <p>The heights come from the server's measured surface. Native worlds draw only those
 * observations. The historical procedural backdrop still fills the gaps in legacy worlds.
 *
 * <p>Two things keep it affordable at kilometre range. Cells are sized <em>by distance</em> — see
 * {@link HorizonGrid}, which owns that rule and is tested directly — so every patch covers roughly
 * the same slice of the view however far out it is, and a horizon kilometres away costs about
 * what the ground below the ship costs. And distance itself is compressed by
 * {@link HorizonProjection}, so all of it fits inside the projection's far plane while every point
 * keeps its exact bearing and elevation.
 *
 * <p>Source geometry is built around a nearby origin and rebuilt when the ship leaves that area.
 * Between rebuilds the shader reprojects the same world offsets from the current eye. The renderer
 * this replaces rebuilt up to ten thousand boxes on the render thread every frame.
 */
public final class PlanetSurfaceMesh {
	/** Bounded allocation; fine world-aligned rings emit one sloped quad per cell. */
    private static final int MAX_QUADS = 160_000;
	/** Landmarks drawn, nearest first — the rest are too far apart to tell from terrain. */
	private static final int MAX_LANDMARKS = 96;
	/** How far the ship may drift from the build origin before the field is rebuilt. */
	private static final double ORIGIN_SLACK = 64.0;
	/** And how far it may climb, since the compression is measured from the eye. */
	private static final double ALTITUDE_SLACK = 48.0;

	/** Positions are true world offsets from the build origin; compressed by the shader each frame — see {@link HorizonProjection}. */
	public final float[] positions;
	public final int[] colours;
    /** Only present on coast meshes. A zero entry retains the measured face colour. */
    final int[] coastVertices;
    /** -1 for ordinary ground/legacy quads, otherwise a current-view cube mask slot. */
    public final int[] orbitalMasks;
    public final List<HorizonOrbitalHandoff.Key> orbitalKeys;
    /** Included object decisions only; built once, never a per-frame catalogue or block scan. */
    private record OrbitalTier(HorizonLandmark mark,OrbitalObjectGeometry.Tier tier){}
    private final List<OrbitalTier> orbitalTiers;
	public final int quads;
	public final double originX;
	public final double originY;
	public final double originZ;
	public final double innerRadius;
	public final double reach;
	final boolean observedOnly;
    final List<HorizonPatch> patches;

	private PlanetSurfaceMesh(float[] positions, int[] colours, int[] coastVertices, int quads, double originX,
							  double originY, double originZ, double innerRadius, double reach,
                              int[] orbitalMasks,List<HorizonOrbitalHandoff.Key> orbitalKeys, boolean observedOnly, List<HorizonPatch> patches) {
        this.patches = List.copyOf(patches);
		this.positions = positions;
        this.orbitalMasks=orbitalMasks;this.orbitalKeys=List.copyOf(orbitalKeys);
        this.orbitalTiers=this.orbitalKeys.stream().map(HorizonOrbitalHandoff.Key::mark).distinct()
            .map(mark->new OrbitalTier(mark,HorizonOrbitalProxy.tierAt(mark,originX,originY,originZ))).toList();
		this.colours = colours;
        this.coastVertices = coastVertices;
		this.quads = quads;
		this.originX = originX;
		this.originY = originY;
		this.originZ = originZ;
		this.innerRadius = innerRadius;
		this.reach = reach;
		this.observedOnly = observedOnly;
	}

	/** True when the ship has wandered off this build, or the view no longer wants its shape. */
	public boolean stale(double camX, double camY, double camZ, double wantedInner, double wantedReach) {
		double dx = camX - originX;
		double dz = camZ - originZ;
		if (dx * dx + dz * dz > ORIGIN_SLACK * ORIGIN_SLACK) return true;
		if (Math.abs(camY - originY) > ALTITUDE_SLACK) return true;
		if (Math.abs(wantedReach - reach) > reach * 0.2) return true;
        if(Math.abs(wantedInner-innerRadius)>Math.max(32.0,innerRadius*.25))return true;
        // The eye can cross2048 by centimetres while remaining inside the ordinary64/48 drift
        // allowance. Keep the old source visible while the normal worker selects the new tier.
        for(var chosen:orbitalTiers)
            if(HorizonOrbitalProxy.tierAt(chosen.mark(),camX,camY,camZ)!=chosen.tier())return true;
        return false;
	}

	/**
	 * Build the field around the eye.
	 *
	 * @param innerRadius where real chunks stop being drawn. Inside it the compression is the
	 *                    identity, so the map continues the real ground with no step at the join.
	 * @param reach       the compressed field's outer shell, inside the far plane
	 */
	public static PlanetSurfaceMesh build(long seed, double camX, double camY, double camZ,
										  double innerRadius, double reach,
										  Set<Long> scarCells, List<HorizonLandmark> landmarks) {
		return build(seed, camX, camY, camZ, innerRadius, reach, scarCells, landmarks, false);
	}

	static PlanetSurfaceMesh build(long seed, double camX, double camY, double camZ,
								   double innerRadius, double reach, Set<Long> scarCells,
								   List<HorizonLandmark> landmarks, boolean observedOnly) {
        return build(seed, camX, camY, camZ, innerRadius, reach, scarCells, landmarks, observedOnly, null, null);
    }

    static PlanetSurfaceMesh build(long seed, double camX, double camY, double camZ,
                                   double innerRadius, double reach, Set<Long> scarCells,
                                   List<HorizonLandmark> landmarks, boolean observedOnly,
                                   PlanetSurfaceMesh previous, long[] changed) {
        return build(seed, camX, camY, camZ, innerRadius, reach, scarCells, landmarks, observedOnly,
                previous, changed, PlanetClientState.INSTANCE.readForMesh(observedOnly));
    }

    static PlanetSurfaceMesh build(long seed, double camX, double camY, double camZ,
                                   double innerRadius, double reach, Set<Long> scarCells,
                                   List<HorizonLandmark> landmarks, boolean observedOnly,
                                   PlanetSurfaceMesh previous, long[] changed, MeshSurfaceReader observations) {
        // Reuse only in the original local coordinate system. The viewing transform
        // remains camera-current on every frame, including frames during upload.
        if (previous != null && (changed == null || previous.observedOnly != observedOnly
                || previous.originX != camX || previous.originY != camY || previous.originZ != camZ))
            previous = null;
		// Keep source coverage beneath the old eye as well: the current camera's near exclusion
        // is evaluated in the shader, so movement cannot expose an old inner hole.
        // Plan coverage rings before emitting. The shader fades the outer edge around the current
        // eye, so cached vertices never retain an old camera-centred opacity circle.
		// The sizing rule itself lives in HorizonGrid, where it is directly testable — see that class
		// for why altitude now refines the grid instead of coarsening it.
        // Use the same revision for ring spacing as for the emitted terrain.
        double ground = observations.eyeGround(camX,camZ,seed,observedOnly);
		double drop = camY - ground;
		HorizonGrid.Plan plan = HorizonGrid.plan(0, HorizonProjection.MAX_TRUE_RADIUS, drop);
        if (observedOnly && observations.coast()) plan=HorizonGrid.coast(plan);
		var rings = new HorizonGrid.Bounds[plan.rings()];
		int terrainQuads = 0;
		for (int ring = 0; ring < rings.length; ring++) {
			var bounds = plan.bounds(ring, camX, camZ, ORIGIN_SLACK);
			rings[ring] = bounds;
			int cell = plan.cells()[ring];
			// Both boundaries are aligned to this pitch. Before the outer-disc crop, the
			// difference in areas bounds exactly the ground faces this ring can write.
			terrainQuads += bounds.cellsAtPitch(cell);
			if (ring > 0) terrainQuads -= rings[ring - 1].cellsAtPitch(cell);
		}
        int initial = previous != null ? previous.quads :
                Math.min(observedOnly ? 4096 : MAX_QUADS, terrainQuads);
        Builder b = new Builder(seed, camX, camY, camZ, scarCells, initial, observedOnly, observations);

        // Count extra quads, so preserving a single peak only spends three.
        // Reserve the complete outer field and landmark allowance first.
        b.detailBudget = Math.max(0, Math.min(SurveyPatch.MAX_DETAILED * SurveyPatch.DETAIL_COST,
                MAX_QUADS - terrainQuads - 4096));

		var patches = new ArrayList<HorizonPatch>(rings.length);
		HorizonGrid.Bounds inner = null;
		for (int ring = 0; ring < rings.length; ring++) {
			var bounds = rings[ring];
			boolean last = ring == rings.length - 1;
			int cell = plan.cells()[ring];
			int outsidePitch = last ? cell : plan.cells()[ring + 1];
			int first = b.quads, budget = b.detailBudget;
            var old = previous != null && ring < previous.patches.size() ? previous.patches.get(ring) : null;
            HorizonPageBounds[] stamp;
            if (old != null && old.reusable(bounds, inner, cell, outsidePitch, budget, changed)
                    && b.quads + old.end() - old.first() < MAX_QUADS - 8) {
                b.copyRing(previous, old);
                stamp = old.stamp();
            } else {
                b.emitRing(bounds, inner, cell, outsidePitch, last);
                stamp = HorizonPageBounds.split(b.positions, first, b.quads);
            }
            patches.add(new HorizonPatch(bounds, inner, cell, outsidePitch, first, b.quads,
                    budget - b.detailBudget, b.detailBudget, stamp));
			inner = bounds;
			if (b.full()) break;
		}

		b.emitLandmarks(landmarks);

		return new PlanetSurfaceMesh(
				b.positions.length == b.quads * 12 ? b.positions : Arrays.copyOf(b.positions, b.quads * 12),
                b.colours.length == b.quads ? b.colours : Arrays.copyOf(b.colours, b.quads),
                b.coastVertices == null ? null : Arrays.copyOf(b.coastVertices, b.quads * 4), b.quads,
                camX, camY, camZ, innerRadius, reach,
                b.orbitalMasks.length == b.quads ? b.orbitalMasks : Arrays.copyOf(b.orbitalMasks,b.quads),
				List.copyOf(b.orbitalKeys.keySet()), observedOnly, patches);
	}

	/** Holds the build's shared state so the emit methods stay readable. */
	private static final class Builder {
		private final long seed;
		private final double camX;
		private final double camY;
		private final double camZ;
		private final Set<Long> scarCells;
		private final boolean observedOnly;
		private float[] positions;
		private int[] colours;
        private int[] coastVertices;
		private int quads;
        private int[] orbitalMasks;
        private final LinkedHashMap<HorizonOrbitalHandoff.Key,Integer> orbitalKeys=new LinkedHashMap<>();
        private int currentMask=-1;
		private final Long2DoubleOpenHashMap heights;
		private final MeshSurfaceReader observations;
		private final PendingImpactMap impacts;
        private HorizonSeedHeights noise;
		private int detailBudget;
		private final double[] patch = new double[16];
        private final int[] detailColours = new int[4];

		Builder(long seed, double camX, double camY, double camZ, Set<Long> scarCells,
				int terrainQuads, boolean observedOnly, MeshSurfaceReader observations) {
			this.observations = observations;
			this.impacts = PlanetClientState.INSTANCE.pendingImpacts();
			this.seed = seed;
			this.camX = camX;
			this.camY = camY;
			this.camZ = camZ;
			this.scarCells = scarCells;
			this.observedOnly = observedOnly;
			this.positions = new float[terrainQuads * 12];
			this.colours = new int[terrainQuads];
			this.orbitalMasks = new int[terrainQuads];
            this.heights = new Long2DoubleOpenHashMap(observedOnly ? 0 : terrainQuads);
			this.heights.defaultReturnValue(Double.NaN);
		}

		boolean full() {
			return quads >= MAX_QUADS - 8;
		}

		void copyRing(PlanetSurfaceMesh prior, HorizonPatch patch) {
            int count = patch.end() - patch.first();
            reserve(quads + count);
            System.arraycopy(prior.positions, patch.first() * 12, positions, quads * 12, count * 12);
            System.arraycopy(prior.colours, patch.first(), colours, quads, count);
            if (prior.coastVertices != null) {
                if (coastVertices == null) coastVertices = new int[colours.length * 4];
                System.arraycopy(prior.coastVertices, patch.first()*4, coastVertices, quads*4, count*4);
            }
            Arrays.fill(orbitalMasks, quads, quads + count, -1);
            detailBudget -= patch.detailUsed();
            quads += count;
        }

        private void reserve(int wanted) {
            if (wanted <= colours.length) return;
            int capacity = Math.min(MAX_QUADS, Math.max(wanted, quads + Math.max(256, quads / 8)));
            positions = Arrays.copyOf(positions, capacity * 12);
            colours = Arrays.copyOf(colours, capacity);
            if (coastVertices != null) coastVertices = Arrays.copyOf(coastVertices, capacity * 4);
            orbitalMasks = Arrays.copyOf(orbitalMasks, capacity);
        }

        void emitRing(HorizonGrid.Bounds bounds, HorizonGrid.Bounds inner, int cell, int outsidePitch,
					  boolean last) {
			int level = PlanetClientState.levelForCell(cell);
            // Share colour refinements across octants so scan order cannot spend
            // the entire allowance in the north. Heights still take priority.
            int[] splits = new int[8];
			double coverage = HorizonProjection.MAX_TRUE_RADIUS + ORIGIN_SLACK;
			for (int z0 = bounds.minZ(); z0 < bounds.maxZ(); z0 += cell) {
				for (int x0 = bounds.minX(); x0 < bounds.maxX(); x0 += cell) {
					if (inner != null && inner.containsCellOrigin(x0, z0)) continue;
					if (full()) return;
					if (last && outsideCoverage(x0, z0, cell, coverage)) continue;
					double centreX = x0 + cell * 0.5;
					double centreZ = z0 + cell * 0.5;
					float measured = observations.height(centreX, centreZ, level);
					if (observedOnly && measured == SurfaceSection.NO_HEIGHT) continue;
					int rgb;
                    int filtered = -1;
					// Actual observations, including repairs, supersede the historical
					// scar tint. A deferred target merely annotates the current patch.
					if (measured != SurfaceSection.NO_HEIGHT) {
                        filtered = observations.areaColour(x0,z0,level,detailColours);
                        rgb = filtered >= 0 ? filtered : observations.colour(centreX, centreZ, level);
                        if (cell < outsidePitch) {
                            double blend = transition(bounds,centreX,centreZ,outsidePitch);
                            if (blend > 0) {
                                int target = observations.areaColour(x0,z0,level+1);
                                if (target >= 0) rgb = blendColour(rgb,target,blend);
                            }
                        }
					} else if (scarred(centreX, centreZ)) {
						rgb = PlanetMap.scarTint();
					} else {
						rgb = PlanetMap.tint(seed, centreX, centreZ, seedHeight(centreX, centreZ));
					}
					int untinted = rgb;
                    rgb = impacts.tint(x0, z0, level, rgb);
					int x1 = x0 + cell;
					int z1 = z0 + cell;
					double y00 = terrainHeight(x0, z0, bounds, cell, outsidePitch);
					double y10 = terrainHeight(x1, z0, bounds, cell, outsidePitch);
					double y11 = terrainHeight(x1, z1, bounds, cell, outsidePitch);
					double y01 = terrainHeight(x0, z1, bounds, cell, outsidePitch);
					if (observedOnly && !Double.isFinite(y00 + y10 + y11 + y01)) continue;
                    if (observedOnly && observations.coast() && rgb == untinted
                            && !observations.measured((int)centreX,(int)centreZ,level)) {
                        // These cells have no observed cuts. Sample colour on the
                        // same world lattice as the relief, including coarse joins.
                        quad(x0,y00,z0, x1,y10,z0, x1,y11,z1, x0,y01,z1, 0xff000000 | rgb);
                        if (coastVertices == null) coastVertices = new int[colours.length * 4];
                        int at = (quads - 1) * 4;
                        coastVertices[at] = tint(x0,z0,bounds,cell,outsidePitch,rgb);
                        coastVertices[at+1] = tint(x1,z0,bounds,cell,outsidePitch,rgb);
                        coastVertices[at+2] = tint(x1,z1,bounds,cell,outsidePitch,rgb);
                        coastVertices[at+3] = tint(x0,z1,bounds,cell,outsidePitch,rgb);
                        continue;
                    }
                    // Sub-chunk vertices already use the measured 8x8 quadrant.
                    // Reapplying all four quadrants per face repeats one crater 64 times.
                    if (cell < SectionKey.BASE_CELL) {
                        quad(x0,y00,z0, x1,y10,z0, x1,y11,z1, x0,y01,z1, 0xff000000|rgb);
                        continue;
                    }
					long relief = measured == SurfaceSection.NO_HEIGHT ? 0L : observations.relief(x0, z0, level);
                    // A full-cell excavation can lose all micro-relief when a new flat
                    // floor is exposed. Do not flatten it back to the four rim heights.
                    double depth = Math.min(Math.min(y00,y10), Math.min(y11,y01))
                            - (measured + SurfaceRelief.mean(relief));
                    boolean affordDetail = detailBudget >= SurveyPatch.DETAIL_COST;
                    boolean summit = detailBudget >= SurveyPatch.FAN_COST && relief == 0
                            && SurveyPatch.summit(measured,y00,y10,y11,y01,cell);
                    var surveyed = measured != SurfaceSection.NO_HEIGHT && (level > 0 && affordDetail || depth >= .25 || summit)
                            ? observations.surveyed(x0,z0,level) : null;
                    boolean children = affordDetail && surveyed != null && level > 0 && filtered < 0
                            && readChildren(x0,z0,cell,level);
                    // A raised transition surface must not manufacture a crater in an
                    // otherwise flat cell. Only the unblended rim can establish a pit.
                    if (surveyed != null && depth >= .25 && cell < outsidePitch
                            && transition(bounds,centreX,centreZ,outsidePitch)>0) {
                        double rim = Math.min(Math.min(cornerHeight(x0,z0,cell),cornerHeight(x1,z0,cell)),
                                Math.min(cornerHeight(x0,z1,cell),cornerHeight(x1,z1,cell)));
                        depth = rim - (measured + SurfaceRelief.mean(relief));
                    }
                    boolean pit = surveyed != null && depth >= .25;
                    if (pit && !children) rgb = SurfaceRelief.shade(rgb, (float)Math.min(16,depth)*16);
                    if (affordDetail && (children || pit || relief != 0 && level <= 1)) {
                        detailBudget -= SurveyPatch.DETAIL_COST;
                        emitRelief(x0, z0, cell, y00, y10, y11, y01, measured, relief, rgb, children);
                    } else if (summit && surveyed != null) {
                        detailBudget -= SurveyPatch.FAN_COST;
                        int quadrant=peakQuadrant(x0,z0,cell,level,measured,surveyed);
                        int dx=quadrant<0 ? cell/2 : cell/4+(quadrant&1)*cell/2;
                        int dz=quadrant<0 ? cell/2 : cell/4+(quadrant>>1)*cell/2;
                        SurveyPatch.fan(patch,y00,y10,y11,y01,measured,(double)dx/cell,(double)dz/cell);
                        emitFan(x0,z0,cell,dx,dz,rgb);
                    } else if (filtered >= 0 && relief == 0 && !pit && detailBudget >= SurveyPatch.FAN_COST
                            && splitMaterial(x0,z0,cell,level,measured,inner,bounds,rgb,splits)) {
                        detailBudget -= SurveyPatch.FAN_COST;
                        // This is a material boundary, not a new peak. Preserve
                        // both the parent slope and the exact shared edge lines.
                        SurveyPatch.fan(patch,y00,y10,y11,y01,(y00+y10+y11+y01)*.25);
                        emitFan(x0,z0,cell,cell/2,cell/2,-1);
					} else {
						int shaded = relief == 0 ? rgb : SurfaceRelief.shade(rgb, SurfaceRelief.mean(relief) * 256f);
						quad(x0, y00, z0, x1, y10, z0, x1, y11, z1, x0, y01, z1, 0xff000000 | shaded);
					}
				}
			}
		}

        /** A sparse finer survey can still identify the winning roof. Never
         * slide it to the parent centre at a pitch transition when the match is unique. */
        private int peakQuadrant(int x,int z,int cell,int level,float peak,SurfaceSection parent) {
            if (level==0 || cell!=SectionKey.cellSize(level)) return -1;
            int material=parent.colour(SectionKey.cellInSection(x,level),SectionKey.cellInSection(z,level));
            int selected=-1;
            for (int i=0;i<4;i++) {
                int a=x+(i&1)*cell/2, b=z+(i>>1)*cell/2;
                var finer=observations.surveyed(a,b,level-1);
                if (finer==null) continue;
                int u=SectionKey.cellInSection(a,level-1), v=SectionKey.cellInSection(b,level-1);
                if (finer.surfaceY(u,v)>peak) return -1;
                if (finer.reliefY(u,v)!=peak || finer.colour(u,v)!=material) continue;
                if (selected>=0) return -1;
                selected=i;
            }
            return selected;
        }

        /** Projected-size refinement with parent fallback, informed by MCRcortex/voxy
         * 1db539c05e86e9d655f4ba4af1a349ef239c938f, traversal_dev.comp and screenspace.glsl.
         * The CPU mesh persists during 6DoF roll, so use a rotation-independent angular
         * bound. areaColour has already verified all four children and the parent. */
        private boolean splitMaterial(int x,int z,int cell,int level,float height,HorizonGrid.Bounds inner,
                                      HorizonGrid.Bounds outer,int rgb,int[] splits) {
            double cx=x+cell*.5, cz=z+cell*.5;
            double dx=cx-camX, dz=cz-camZ, dy=height-camY;
            int octant=(dx<0?1:0) | (dz<0?2:0) | (Math.abs(dx)>Math.abs(dz)?4:0);
            if (splits[octant]>=32) return false;
            // At a 768px focal length the half-cell fades between four and two pixels.
            double distance2=(dx*dx+dy*dy+dz*dz)/(cell*cell);
            if (distance2>=192*192) return false;
            int nw=detailColours[0], ne=detailColours[1], sw=detailColours[2], se=detailColours[3];
            if (nw==ne && nw==sw && nw==se) return false;
            // Contrast between opposite edge means rejects high-frequency
            // checkerboards while retaining coherent shores, roads and roof edges.
            int contrast=0;
            for (int shift=0;shift<=16;shift+=8) {
                int a=nw>>shift&255, b=ne>>shift&255, c=sw>>shift&255, d=se>>shift&255;
                contrast=Math.max(contrast,Math.max(Math.abs(a+b-c-d),Math.abs(a+c-b-d)));
            }
            if (contrast<=64) return false;
            double edge=Math.min(Math.min(cx-outer.minX(),outer.maxX()-cx),
                    Math.min(cz-outer.minZ(),outer.maxZ()-cz));
            if (inner!=null) edge=Math.min(edge,Math.max(Math.max(inner.minX()-cx,cx-inner.maxX()),
                    Math.max(inner.minZ()-cz,cz-inner.maxZ())));
            // The neighbouring ring blends into this parent's area colour. Leave
            // the first row untouched and bring detail in over the next two rows.
            double weight=Math.clamp((edge/cell-.5)*.5,0.0,1.0)
                    * Math.min(1.0,(192*192-distance2)/(192*192-96*96))
                    * Math.min(1.0,(contrast-64)/96.0);
            if (weight<=0) return false;
            weight=weight*weight*(3-2*weight);
            for (int i=0;i<4;i++) {
                int child=impacts.tint(x+(i&1)*cell/2,z+(i>>1)*cell/2,level-1,detailColours[i]);
                detailColours[i]=blendColour(rgb,child,weight);
            }
            splits[octant]++;
            return true;
        }

        private void emitFan(int x,int z,int cell,int dx,int dz,int rgb) {
            for (int row=0;row<2;row++) for (int col=0;col<2;col++) {
                int i=row*3+col;
                int x0=x+(col==0?0:dx), z0=z+(row==0?0:dz);
                int x1=x+(col==0?dx:cell), z1=z+(row==0?dz:cell);
                quad(x0,patch[i],z0, x1,patch[i+1],z0,
                        x1,patch[i+4],z1, x0,patch[i+3],z1, 0xff000000|(rgb<0 ? detailColours[2*row+col] : rgb));
            }
        }

        /** A max-height mip conceals deep changes to any of its three lower children.
         * Recover their true centres only if all four cells are known and still agree
         * with the measured parent silhouette. A flat area retains its single quad. */
        private boolean readChildren(int x, int z, int cell, int level) {
            if (cell != SectionKey.cellSize(level)) return false;
            var finer = observations.steepChildren(x,z,level);
            if (finer == null) return false;
            int u = SectionKey.cellInSection(x,level-1), v = SectionKey.cellInSection(z,level-1);
            for (int i=0; i<4; i++) {
                int dx=i&1, dz=i>>1, a=u+dx, b=v+dz;
                patch[5+dx+4*dz] = finer.reliefY(a,b);
                int rgb = impacts.tint(x+dx*cell/2,z+dz*cell/2,level-1,finer.colour(a,b));
                detailColours[i] = SurfaceRelief.shade(rgb, SurfaceRelief.mean(finer.relief(a,b))*256f);
            }
            return true;
        }

        private static int average(int a,int b,int c,int d) {
            int rb=(a&0xff00ff)+(b&0xff00ff)+(c&0xff00ff)+(d&0xff00ff);
            int g=(a&0xff00)+(b&0xff00)+(c&0xff00)+(d&0xff00);
            return ((rb>>2)&0xff00ff) | ((g>>2)&0xff00);
        }

		/** Keep every outer edge on the original source-space line. The four interior
		 * vertices are the real quadrant samples, never displaced by a deferred marker.
		 * Subtract from the peak once, not from the already lowered mean. */
		private void emitRelief(int x, int z, int cell, double nw, double ne, double se, double sw,
								float mean, long profile, int rgb, boolean children) {
            SurveyPatch.fill(patch,nw,ne,se,sw,mean,profile,children);
			for (int row = 0; row < 3; row++) {
				double z0 = z + SurveyPatch.offset(cell,row), z1 = z + SurveyPatch.offset(cell,row + 1);
				int north = (row >> 1) * 2, south = ((row + 1) >> 1) * 2;
				for (int col = 0; col < 3; col++) {
					double x0 = x + SurveyPatch.offset(cell,col), x1 = x + SurveyPatch.offset(cell,col + 1);
					int i = col + 4 * row;
					// Blend only measured loss across quadrant borders. The edge vertices
					// contain neighbouring elevations, which would darken intact slopes.
					int left = col >> 1, right = (col + 1) >> 1;
                    int colour = children ? average(detailColours[north+left],detailColours[north+right],
                            detailColours[south+left],detailColours[south+right]) : SurveyPatch.colour(rgb,profile,col,row);
					quad(x0, patch[i], z0, x1, patch[i + 1], z0, x1, patch[i + 5], z1,
							x0, patch[i + 4], z1, 0xff000000 | colour);
				}
			}
		}

		/** Native fallbacks meet at the average of neighbouring measured cells of this pitch. */
		private double observedCorner(int x, int z, int cell, int level) {
            // Both coarse faces and fine-ring joins pass through this function.
            if (level > 0 && cell == SectionKey.cellSize(level)) {
                double refined = observations.refinedCorner(x,z,level);
                if (Double.isFinite(refined)) return refined;
            }
			double sum = 0;
			int count = 0;
			int half = cell / 2;
			for (int dz = -half; dz <= half; dz += cell) for (int dx = -half; dx <= half; dx += cell) {
				float height = cell < SectionKey.BASE_CELL ? observations.fineHeight(x+dx,z+dz)
                        : observations.height(x + dx, z + dz, level);
				if (height == SurfaceSection.NO_HEIGHT) continue;
				sum += height;
				count++;
			}
			return count == 0 ? Double.NaN : sum / count;
		}

		/** Crop only the final patch, keeping the current eye's entire faded disc during cached drift. */
		private boolean outsideCoverage(int x, int z, int cell, double coverage) {
			double dx = Math.max(0, Math.max(x - camX, camX - x - cell));
			double dz = Math.max(0, Math.max(z - camZ, camZ - z - cell));
			return dx * dx + dz * dz > coverage * coverage;
		}

        /** Ramp from full detail to the next lattice over two coarse cells.
         * The minimum distance handles corners once instead of blending each axis twice. */
        private static double transition(HorizonGrid.Bounds bounds,double x,double z,int pitch) {
            double distance = Math.min(Math.min(x-bounds.minX(),bounds.maxX()-x),
                    Math.min(z-bounds.minZ(),bounds.maxZ()-z));
            double t = Math.clamp(1-distance/(2*pitch),0.0,1.0);
            return t*t*(3-2*t);
        }

        private static int blendColour(int from,int to,double t) {
            int r = (int)Math.round(interpolate(from>>16,to>>16,t));
            int g = (int)Math.round(interpolate(from>>8&255,to>>8&255,t));
            int b = (int)Math.round(interpolate(from&255,to&255,t));
            return r<<16 | g<<8 | b;
        }

        private int tint(int x, int z, HorizonGrid.Bounds bounds, int cell, int pitch, int fallback) {
            int local = observations.coastColour(x,z);
            if (local < 0) return 0xff000000 | fallback;
            double t = cell < pitch ? transition(bounds,x,z,pitch) : 0;
            if (t == 0) return 0xff000000 | local;
            int dx = Math.floorMod(x,pitch), dz = Math.floorMod(z,pitch);
            int north = rowColour(x-dx,z-dz,dx,pitch);
            if (north < 0) return 0xff000000 | local;
            if (dz > 0) {
                int south = rowColour(x-dx,z-dz+pitch,dx,pitch);
                if (south < 0) return 0xff000000 | local;
                north = blendColour(north,south,(double)dz/pitch);
            }
            return 0xff000000 | blendColour(local,north,t);
        }

        private int rowColour(int x,int z,int offset,int pitch) {
            int west = observations.coastColour(x,z);
            if (offset == 0 || west < 0) return west;
            int east = observations.coastColour(x+pitch,z);
            return east < 0 ? east : blendColour(west,east,(double)offset/pitch);
        }

        /** Fine boundary points sit on the exact coarse edge. Interior points
         * approach its slope gradually, without inventing missing survey cells. */
        private double terrainHeight(int x, int z, HorizonGrid.Bounds bounds, int cell, int outsidePitch) {
            if (cell >= outsidePitch) return cornerHeight(x,z,cell);
            double blend = transition(bounds,x,z,outsidePitch);
            if (blend == 0) return cornerHeight(x,z,cell);
            int dx = Math.floorMod(x,outsidePitch), dz = Math.floorMod(z,outsidePitch);
            double coarse = joinAt(x-dx,z-dz,outsidePitch,0,dx,outsidePitch);
            if (dz != 0) {
                double south = joinAt(x-dx,z-dz+outsidePitch,outsidePitch,0,dx,outsidePitch);
                coarse = interpolate(coarse,south,dz/(double)outsidePitch);
            }
            if (!Double.isFinite(coarse)) return cornerHeight(x,z,cell);
            if (blend == 1) return coarse;
            return interpolate(cornerHeight(x,z,cell),coarse,blend);
        }

		private double joinAt(int x, int z, int dx, int dz, int offset, int pitch) {
			double start = cornerHeight(x, z, pitch);
			return offset == 0 ? start : interpolate(start, cornerHeight(x + dx, z + dz, pitch),
					offset / (double) pitch);
		}

		private double cornerHeight(int x, int z, int pitch) {
			return observedOnly ? observedCorner(x, z, pitch, PlanetClientState.levelForCell(pitch))
					: surfaceHeight(x, z);
		}

		private static double interpolate(double a, double b, double t) {
			return a + (b - a) * t;
		}

		/**
		 * Stand the built world up out of the terrain.
		 *
		 * <p>A locator is a mast and a dish; a megacity is a handful of towers of different heights.
		 * Four boxes at most, from the catalogue entry's own footprint and height — enough that the
		 * thing on the horizon is recognisably the thing you would fly to, which a single grey box
		 * never is.
		 */
		void emitLandmarks(List<HorizonLandmark> landmarks) {
			int drawn = 0;
			for (HorizonLandmark mark : landmarks) {
				if (full() || drawn >= MAX_LANDMARKS) return;
				if (!mark.drawable()) continue;
                if(HorizonOrbitalProxy.authored(mark.kind())) {
                    double dx=mark.x()-camX,dy=mark.y()-camY,dz=mark.z()-camZ;
                    if(Math.sqrt(dx*dx+dy*dy+dz*dz)>HorizonProjection.MAX_TRUE_RADIUS)continue;
                    var pieces=new ArrayList<HorizonOrbitalHandoff.Piece>();
                    var objectKeys=new LinkedHashMap<HorizonOrbitalHandoff.Key,Integer>();
                    for(var box:HorizonOrbitalProxy.boxes(mark,camX,camY,camZ)) {
                        for(var piece:HorizonOrbitalHandoff.split(box)) {
                            pieces.add(piece);objectKeys.putIfAbsent(new HorizonOrbitalHandoff.Key(mark,piece.cube()),0);
                        }
                    }
                    // All pieces, masks and six faces fit or the whole object is omitted.
                    if(!pieces.isEmpty()&&pieces.size()*6<=MAX_QUADS-8-quads
                        &&objectKeys.size()<=HorizonOrbitalHandoff.MAX_CUBES_PER_OBJECT
                        &&orbitalKeys.size()+objectKeys.size()<=HorizonOrbitalHandoff.MAX_MASKS) {
                        for(var key:objectKeys.keySet())orbitalKeys.putIfAbsent(key,orbitalKeys.size());
                        for(var piece:pieces) {
                            currentMask=orbitalKeys.get(new HorizonOrbitalHandoff.Key(mark,piece.cube()));
                            orbitalBox(piece.box());
                        }
                        currentMask=-1;drawn++;
                    }
                    continue;
                }
				double dx = mark.x() - camX;
				double dz = mark.z() - camZ;
				double d = Math.sqrt(dx * dx + dz * dz);
				if (d > HorizonProjection.MAX_TRUE_RADIUS) continue;


				float observed = observations.height(mark.x(), mark.z(), 0);
				double base = observed != SurfaceSection.NO_HEIGHT ? observed
						: observedOnly ? Double.NaN : Math.max(PlanetMap.height(seed, mark.x(), mark.z()), PlanetMap.SEA_LEVEL);
				double groundTop = mark.baseY(base);
				if (!Double.isFinite(groundTop)) continue;
				float alpha = 1f;
				int rgb = mark.colour();
				double half = mark.halfWidth();
				double height = mark.height();

				switch (mark.kind()) {
					case MEGA_LOCATOR, LOCATOR -> {
						// Mast, then the dish near the top — the Spark read, and the reason a
						// locator is legible from kilometres out.
						box(mark.x(), groundTop, mark.z(), half * 0.22, height, rgb, alpha);
						double dishY = groundTop + height * 0.82;
						box(mark.x(), dishY, mark.z(), half * 1.15, height * 0.1, rgb, alpha);
						box(mark.x(), groundTop, mark.z(), half * 0.7, height * 0.12, rgb, alpha);
					}
					case MEGACITY -> {
						// A skyline, not a slab: heights vary by position so the outline is ragged.
						for (int i = 0; i < 5; i++) {
							double ang = i * (Math.PI * 2 / 5);
							double ox = mark.x() + Math.cos(ang) * half * 0.55;
							double oz = mark.z() + Math.sin(ang) * half * 0.55;
							double th = height * (0.45 + 0.55 * frac(mark.x() + i * 31, mark.z() + i * 17));
							box(ox, groundTop, oz, half * 0.22, th, rgb, alpha);
						}
						box(mark.x(), groundTop, mark.z(), half * 0.85, height * 0.25, rgb, alpha);
					}
					case INDUSTRIAL_COMPLEX, STATION -> {
						box(mark.x(), groundTop, mark.z(), half * 0.9, height * 0.45, rgb, alpha);
						box(mark.x() + half * 0.4, groundTop, mark.z(), half * 0.18, height, rgb, alpha);
					}
					case IRON_GUILD -> {
						box(mark.x(), groundTop, mark.z(), half * 0.8, height * 0.5, rgb, alpha);
						box(mark.x(), groundTop, mark.z(), half * 0.25, height, rgb, alpha);
					}
					case SCORCHED_TOWN -> {
						box(mark.x(), groundTop, mark.z(), half * 0.9, height * 0.3, rgb, alpha);
						box(mark.x() - half * 0.3, groundTop, mark.z(), half * 0.14, height * 0.8, rgb, alpha);
					}
					case LUNAR_BASE, CRASHED_UFO -> box(mark.x(), groundTop, mark.z(),
							half, height * 0.35, rgb, alpha);
					default -> box(mark.x(), groundTop, mark.z(), half * 0.6, height, rgb, alpha);
				}
				drawn++;
			}
		}

        /** Six faces: authored orbital objects can be viewed from below and in every 6DoF attitude. */
        private void orbitalBox(HorizonOrbitalProxy.Box b) {
            double x0=b.minX(),y0=b.minY(),z0=b.minZ(),x1=b.maxX(),y1=b.maxY(),z1=b.maxZ();
            int top=argb(b.colour(),1,1),side=argb(b.colour(),.72f,1),dark=argb(b.colour(),.55f,1);
            // Outward winding for every closed solid; the authored-only shader policy can
            // reject rear walls without enabling culling on ground/legacy single-sided geometry.
            quad(x0,y1,z0,x0,y1,z1,x1,y1,z1,x1,y1,z0,top);
            quad(x0,y0,z0,x1,y0,z0,x1,y0,z1,x0,y0,z1,dark);
            quad(x0,y0,z0,x0,y1,z0,x1,y1,z0,x1,y0,z0,side);
            quad(x0,y0,z1,x1,y0,z1,x1,y1,z1,x0,y1,z1,side);
            quad(x0,y0,z0,x0,y0,z1,x0,y1,z1,x0,y1,z0,dark);
            quad(x1,y0,z0,x1,y1,z0,x1,y1,z1,x1,y0,z1,dark);
        }

		/** Five faces of an upright box — the bottom is never seen from outside the field. */
		private void box(double cx, double baseY, double cz, double half, double height,
						 int rgb, float alpha) {
			if (full()) return;
			double x0 = cx - half;
			double x1 = cx + half;
			double z0 = cz - half;
			double z1 = cz + half;
			double y0 = baseY;
			double y1 = baseY + Math.max(1.0, height);
			int top = argb(rgb, 1f, alpha);
			int side = argb(rgb, 0.72f, alpha);
			int dark = argb(rgb, 0.55f, alpha);
			quad(x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, top);
			quad(x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, side);
			quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, side);
			quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, dark);
			quad(x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, dark);
		}

		private float seedHeight(double x, double z) {
            if (noise == null) noise = HorizonSeedHeights.forSeed(seed);
            return noise.at(x,z);
        }

        private double surfaceHeight(int x, int z) {
			long key = ((long) x << 32) ^ (z & 0xffffffffL);
			double value = heights.get(key);
			if (Double.isNaN(value)) {
				// Only an unsurveyed procedural ocean has a synthetic sea-level floor.
				value = SurfaceInterpolation.groundHeight(x, z, HorizonGrid.MIN_CELL,
						observations::height, (sx, sz) -> Math.max(PlanetMap.SEA_LEVEL, seedHeight(sx, sz)));
				heights.put(key, value);
			}
			return value;
		}

		private boolean scarred(double worldX, double worldZ) {
			if (scarCells.isEmpty()) return false;
			int cx = Math.floorDiv((int) Math.floor(worldX), 32);
			int cz = Math.floorDiv((int) Math.floor(worldZ), 32);
			return scarCells.contains(((long) cx << 32) ^ (cz & 0xffffffffL));
		}

		/** Writes source offsets; compression is performed from the current eye in the shader. */
		private void quad(double x0, double y0, double z0, double x1, double y1, double z1,
						  double x2, double y2, double z2, double x3, double y3, double z3,
						  int argb) {
			if (full()) return;
			reserve(quads + 1);
			int i = quads * 12;
			project(i, x0, y0, z0);
			project(i + 3, x1, y1, z1);
			project(i + 6, x2, y2, z2);
			project(i + 9, x3, y3, z3);
			colours[quads] = argb;
            orbitalMasks[quads]=currentMask;
			quads++;
		}

		private void project(int at, double worldX, double worldY, double worldZ) {
			double dx = worldX - camX;
			double dy = worldY - camY;
			double dz = worldZ - camZ;
			positions[at] = (float) dx;
            positions[at + 1] = (float) dy;
            positions[at + 2] = (float) dz;
		}
	}

	private static float frac(double a, double b) {
		long h = (long) a * 0x9E3779B97F4A7C15L ^ (long) b * 0xC2B2AE3D27D4EB4FL;
		h ^= h >>> 31;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 33;
		return ((h >>> 11) & 0xFFFFL) / (float) 0xFFFF;
	}

	private static int argb(int rgb, float shade, float alpha) {
		int r = (int) (((rgb >> 16) & 0xFF) * shade);
		int g = (int) (((rgb >> 8) & 0xFF) * shade);
		int b = (int) ((rgb & 0xFF) * shade);
		int a = (int) (Math.max(0f, Math.min(1f, alpha)) * 255f);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}
}
