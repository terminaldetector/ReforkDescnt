package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity;
import com.terminaldetector.drmd.mixin.client.CameraAccessor;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Draws the far side of a linked portal on its face — the second thing DRMD does with
 * {@link OffscreenWorldView}, and the reason that class exists separately from the mirror's.
 *
 * <p>The only real difference from {@code MirrorReflectionRenderer} is where the camera goes. A mirror
 * reflects it through the glass, which flips handedness; a portal <em>carries</em> it to the partner,
 * which does not. Standing a step in front of one end puts the virtual eye a step behind the other,
 * looking out through it — the same map {@code PortalCrossing.exitFor} uses to carry a traveller, minus
 * the clearance step, so what you see through a portal is where walking into it puts you.
 *
 * <p>Everything else — the off-screen target, the scissored blit, the clip plane at the destination,
 * the one-view-at-a-time rule — belongs to {@link OffscreenWorldView} and is shared.
 *
 * <p><b>Only from the front.</b> A portal is entered from its face, so it is looked through from its
 * face too. Without that check the back of a portal would show the destination as well, which is not
 * what a portal is and does not match what walking into the back of one does (nothing).
 *
 * <p>The view is controlled by {@link DescentConfig#portalSeeThrough}.
 * CI cannot tell whether any of this paints the right picture. The diagnosis for a wrong result splits
 * the same four ways as the mirror's — see {@code docs/PORTAL_RENDERING.md} — with one addition
 * specific to a portal: a view that looks like the <em>back</em> of the destination block, rather than
 * the room in front of it, means the clip plane did not apply, so start at
 * {@link ObliqueNearPlane}.
 */
public final class PortalSeeThroughRenderer {
	private PortalSeeThroughRenderer() {}

	/** Same close-range diagnostic distance the mirror uses; not a gameplay render distance. */
	private static final double BASE_RENDER_RANGE = 24.0;
	private static final int SCAN_CHUNK_RADIUS = 2;
	private static final int SCAN_PERIOD_TICKS = 20;
	private static List<PortalMosaic> views = List.of();
	/**
	 * Portals drawn through per frame. Each is a whole extra world render, and this cap — not the
	 * distance gate — is what bounds the cost. With the mirror's own cap that is four extra renders in
	 * the worst frame, with both features enabled.
	 */
	private static final int MAX_PORTALS_PER_FRAME = 2;

    private record Approach(MirrorScanner.PortalFace face, Vec3d eye, int epoch, long time) {}
    private static Approach approach;
    // Valid only during the nested world pass or its terrain-only shaderpack equivalent.
    private static BlockPos activeSource;
    public static BlockPos activeSource() { return activeSource; }

	private static int scanAge = SCAN_PERIOD_TICKS;
    private static net.minecraft.client.world.ClientWorld scannedWorld;
	private static List<MirrorScanner.PortalFace> cachedPortals = List.of();

	/** How many faces the last scan found — a fact the diagnostics report needs and a log line has not. */
	public static int scannedCount() {
		return cachedPortals.size();
	}

	public static void register() {
        com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity.bindClientInvalidation(()->scanAge=SCAN_PERIOD_TICKS);
		ClientTickEvents.END_CLIENT_TICK.register(PortalSeeThroughRenderer::onClientTick);
	}

	/** Once a second, like the mirror scan: a link is placed and broken far more slowly than it is drawn. */
	private static void onClientTick(MinecraftClient mc) {
        if (mc.world != scannedWorld || mc.player == null || !DescentConfig.portalSeeThrough || !DescentClientState.enabled)
            approach = null;
        if(mc.world!=scannedWorld){cachedPortals=List.of();views=List.of();scanAge=SCAN_PERIOD_TICKS;scannedWorld=mc.world;}
        if(!DescentConfig.portalSeeThrough){cachedPortals=List.of();views=List.of();scanAge=SCAN_PERIOD_TICKS;return;}
		if (mc.player == null || mc.world == null) {
			cachedPortals = List.of();
            views=List.of();
			return;
		}
		if (++scanAge < SCAN_PERIOD_TICKS) return;
		scanAge = 0;
		cachedPortals = MirrorScanner.findLinkedNearby(mc.world, mc.player.getBlockPos(), SCAN_CHUNK_RADIUS);
        views = PortalMosaic.collect(cachedPortals);
	}

	static void renderFrame(OffscreenWorldView.Frame frame) {
		if (!DescentConfig.portalSeeThrough) return;
		// Shared with the mirror renderer, deliberately: both draw into the same single off-screen
		// target, so neither may start while the other is running. Checked before anything is counted,
		// so a nested frame never reports on the outer one's behalf.
		if (OffscreenWorldView.busy()) return;

		Camera camera = frame.camera();
		CameraAccessor accessor = (CameraAccessor) camera;
		Matrix4f outerProjection = frame.projection();
		Matrix4f outerPosition = frame.position();
		Vec3d cameraPos = camera.getPos();

        // The local eye may already be behind the plane, while the last server-authoritative
        // position still belongs to this side. Reuse the one live pass and the real rotated
        // camera. No extra framebuffer, full-screen copy, or mutation of the flight controller.
        var transit = passage(camera);
        if (transit != null && renderThrough(frame, accessor, camera, outerProjection, outerPosition, transit, PortalMosaic.single(transit).masks())) {
            // Hovering just inside the projection near plane still counts as being
            // in front. Start the timeout on the final front-facing sample.
            if (cameraPos.subtract(approach.face.planePoint()).dotProduct(approach.face.normal()) > 0)
                approach = new Approach(approach.face,cameraPos,approach.epoch,System.nanoTime());
            PortalViewDiagnostics.report("portal", "drawing transit");
            return;
        }
        approach = null;
		int facing = 0;
		int inRange = 0;
        record Visible(MirrorScanner.PortalFace portal, PortalMosaic view, double distance) {}
        List<Visible> visible = new ArrayList<>();
        for (var view : views) {
            var anchor = view.faces().getFirst();
            if (cameraPos.subtract(anchor.planePoint()).dotProduct(anchor.normal()) <= 0) continue;
            facing++;
            var nearest = view.nearest(cameraPos);
            double distance = cameraPos.distanceTo(nearest.planePoint());
            if (!MirrorRenderGate.shouldRender(OffscreenWorldView.depth(),
                    MirrorRenderGate.DEFAULT_MAX_RECURSION_DEPTH, distance, BASE_RENDER_RANGE)) continue;
            inRange++;
            // Real depth-tested masks clip individual tiles, including holes in a wall.
            if (!nearest.tile() && !hasLineOfSight(camera,nearest)) continue;
            visible.add(new Visible(nearest,view,distance));
        }
        visible.sort(Comparator.comparingDouble(Visible::distance));
        int drawn = 0;
        for (var item : visible) {
            if (drawn >= MAX_PORTALS_PER_FRAME) break;
            var portal = item.portal();
            if (renderThrough(frame, accessor, camera, outerProjection, outerPosition, portal, item.view().masks())) {
                drawn++;
                if (approach == null && pilotView(camera) && portal.faceSize() == 2 * PortalPanelBlock.HALF_SPAN) {
                    double depth = cameraPos.subtract(portal.planePoint()).dotProduct(portal.normal());
                    if (depth > 0 && depth <= PortalPassage.RANGE)
                        approach = new Approach(portal,cameraPos,ShipAttitudeClient.portalEpoch,System.nanoTime());
                }
            }
		}

		PortalViewDiagnostics.report("portal", drawn > 0
				? "drawing " + drawn + " of " + cachedPortals.size()
				: PortalViewDiagnostics.whyNothingDrawn(cachedPortals.size(), facing, inRange, visible.size()));
	}

    private static boolean pilotView(Camera camera) {
        var mc = MinecraftClient.getInstance();
        return DescentClientState.enabled && !camera.isThirdPerson() && mc.player != null
                && camera.getFocusedEntity() == mc.player && mc.player.isAlive() && !mc.player.isSpectator();
    }

    private static MirrorScanner.PortalFace passage(Camera camera) {
        var a = approach;
        if (a == null || !pilotView(camera) || a.epoch != ShipAttitudeClient.portalEpoch) return null;
        var face = a.face;
        var n = face.normal();
        double shift = PortalPassage.advance(toPure(a.eye),toPure(camera.getPos()),toPure(face.planePoint()),
                toPure(n),(face.faceSize()-.25)*.5,System.nanoTime()-a.time,
                -new Vec3d(camera.getHorizontalPlane()).dotProduct(n));
        if (shift <= 0 || !cachedPortals.contains(face) || !fixedLink(face)) return null;

        // Both planes move together, preserving the view transform. Limit the virtual eye to
        // the first open block at the exit until the server confirms the actual travel.
        var mask = face.planePoint().subtract(n.multiply(shift));
        var exit = face.destPoint().add(face.destNormal().multiply(Math.min(shift,1)));
        return new MirrorScanner.PortalFace(face.pos(),face.facing(),mask,n,face.faceSize(),exit,face.destNormal(),false);
    }

    private static boolean fixedLink(MirrorScanner.PortalFace face) {
        var world = MinecraftClient.getInstance().world;
        if (world == null || world != scannedWorld) return false;
        var access = WorldAccess.of(world);
        if (access.readIfLoaded(face.pos()).isEmpty()
                || !(world.getBlockEntity(face.pos()) instanceof PortalPanelBlockEntity panel)
                || panel.projectorOwner() != null || !panel.isLinked()
                || panel.getCachedState().get(PortalPanelBlock.FACING) != face.facing()
                || panel.getCachedState().get(PortalPanelBlock.CHANNEL) != 0
                || panel.getLinkPartnerDim() != null && !panel.getLinkPartnerDim().equals(world.getRegistryKey())) return false;
        var dest = panel.getLinkPartnerPos();
        return dest != null && Vec3d.ofCenter(dest).add(face.destNormal().multiply(.5)).equals(face.destPoint())
                && access.readIfLoaded(dest).isPresent()
                && world.getBlockEntity(dest) instanceof PortalPanelBlockEntity partner
                && partner.projectorOwner() == null && partner.getCachedState().get(PortalPanelBlock.CHANNEL) == 0
                && Vec3d.of(partner.getCachedState().get(PortalPanelBlock.FACING).getVector()).equals(face.destNormal())
                && (partner.getLinkPartnerDim() == null || partner.getLinkPartnerDim().equals(world.getRegistryKey()))
                && partner.isLinked() && face.pos().equals(partner.getLinkPartnerPos());
    }

	/** @return true when the view actually reached the screen, false when it was skipped. */
	private static boolean renderThrough(OffscreenWorldView.Frame frame, CameraAccessor accessor, Camera camera,
			Matrix4f outerProjection, Matrix4f outerPosition,
			MirrorScanner.PortalFace portal, List<PortalTransform.Vec3[]> masks) {
		Vec3d cameraPos = camera.getPos();

		PortalTransform.Vec3 srcPlane = toPure(portal.planePoint());
		PortalTransform.Vec3 srcNormal = toPure(portal.normal());
		PortalTransform.Vec3 dstPlane = toPure(portal.destPoint());
		PortalTransform.Vec3 dstNormal = toPure(portal.destNormal());

		// A step in front of this end becomes a step behind the other, looking out through it. Same
		// transform PortalCrossing.exitFor carries a traveller with, so the view agrees with the walk.
		PortalTransform.Vec3 movedPos =
				PortalTransform.transformPoint(toPure(cameraPos), srcPlane, srcNormal, dstPlane, dstNormal, 1.0);
		PortalTransform.Vec3 look = PortalTransform.yawPitchToVector(camera.getYaw(), camera.getPitch());
		PortalTransform.Vec3 movedLook = PortalTransform.cameraRotation(srcNormal, dstNormal).rotate(look);
		PortalTransform.YawPitch movedAngles = PortalTransform.vectorToYawPitch(movedLook);

		// This end's face on screen, measured with the outer camera before anything moves. Bailing here
		// also skips a whole world render, which is the expensive half.
		MirrorScreenBounds.Box box = MirrorReflectionRenderer.screenBox(outerProjection, outerPosition, masks, cameraPos);
		if (!box.valid()) return false;

		// The destination's own plane is the clip plane: the moved camera stands behind it, so without
		// this the portal would show the back of the block it leads to and the wall around it.
        activeSource=portal.pos();
        try {
            return OffscreenWorldView.render(frame,accessor,fromPure(movedPos),
                    (float)movedAngles.yawDegrees(),(float)movedAngles.pitchDegrees(),
                    portal.destPoint(),portal.destNormal(),box,
                    PortalViewMatrix.through(outerPosition,PortalTransform.cameraRotation(srcNormal,dstNormal)),false, masks, false);
        } finally {
            activeSource=null;
        }
	}

    // A pillar in front of the centre need not hide the whole aperture. Keep the
    // common case at one ray. The depth buffer masks the actual foreground pixels.
    private static boolean hasLineOfSight(Camera camera, MirrorScanner.PortalFace portal) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return false;
        if (visible(mc, camera, portal, portal.planePoint())) return true;
        if (portal.faceSize() <= 1) return false;
        var corners = MirrorScreenBounds.faceCorners(toPure(portal.planePoint()),toPure(portal.normal()),
                portal.faceSize() - .5);
        for (var corner : corners) if (visible(mc, camera, portal, fromPure(corner))) return true;
        return false;
    }

    private static boolean visible(MinecraftClient mc, Camera camera, MirrorScanner.PortalFace portal, Vec3d sample) {
        var hit = mc.world.raycast(new RaycastContext(camera.getPos(), sample, RaycastContext.ShapeType.VISUAL,
                RaycastContext.FluidHandling.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(portal.pos());
    }

	private static PortalTransform.Vec3 toPure(Vec3d v) {
		return new PortalTransform.Vec3(v.x, v.y, v.z);
	}

	private static Vec3d fromPure(PortalTransform.Vec3 v) {
		return new Vec3d(v.x(), v.y(), v.z());
	}
}
