package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.network.BeltCatalogueSync;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.LunarDebrisBelt;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitRecord;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltContact;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltStationFrame;
import com.terminaldetector.drmd.world.orbit.BeltArcMember;
import com.terminaldetector.drmd.world.orbit.CitadelFragment;
import com.terminaldetector.drmd.world.orbit.OrbitalBeltSector;
import com.terminaldetector.drmd.world.orbit.StationTrace;
import com.terminaldetector.drmd.world.orbit.StationSignal;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientEntityEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/** Analytic tracks and remote physical sections. A tracked local body always owns its silhouette. */
public final class BeltCatalogueRenderer {
    private static final int SECTORS = OrbitalBeltSector.values().length;
    private static final int STATION_SLOTS = SECTORS + OrbitalBeltSector.LASER_DOCK.maxMember()+CitadelFragment.MODEL_COUNT+2;
    private static final int LUNAR_VARIANTS = LunarDebrisBelt.VARIANTS;
    private static final LunarDebrisView LUNAR = new LunarDebrisView();
    private static final BeltBodyMesh.Model[] MODELS = new BeltBodyMesh.Model[STATION_SLOTS + LUNAR_VARIANTS];
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(job -> {
        var thread = new Thread(job, "drmd-belt-mesh");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 2);
        return thread;
    });
    private record PendingModel(int slot, CompletableFuture<BeltBodyMesh> data) {}
    private static PendingModel pending;
    private static final Set<UUID> HANDED_OFF = new HashSet<>();
    private static List<BeltContact> tracks = List.of();
    private static List<StationTrace> parts=List.of();
    private static int unpowered;
    private static StationSignal status=StationSignal.UNKNOWN;

    public static StationSignal status(ClientWorld world) {
        return world!=null && world==source ? status : StationSignal.UNKNOWN;
    }
    private static Optional<BeltStationFrame> station = Optional.empty();
    private static BeltCatalogueSync.StationStrike strike;
    private static ClientWorld source;
    private static ShaderProgram shader;
    private static boolean failed;
    private static final ArrayList<Draw> visible = new ArrayList<>();
    private record Draw(int mesh, BeltContact track, StationTrace part, AsteroidOrbitRecord.Pose pose, double distanceSquared, float clipW) {
        List<BlockBodyEntity.Cell> design() {
            if (mesh >= STATION_SLOTS) return LunarDebrisBelt.design(mesh - STATION_SLOTS);
            return part == null ? track.sector().orbitalGeometry(track.member()) : part.design();
        }
    }

    private static void lunarFragment(int index, AsteroidOrbitRecord.Pose pose, double distanceSquared, float clipW) {
        visible.add(new Draw(STATION_SLOTS + index % LUNAR_VARIANTS, null, null, pose, distanceSquared, clipW));
    }

    private BeltCatalogueRenderer() {}

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(context -> context.register(
                Identifier.of("drmd", "belt_geometry"), VertexFormats.POSITION_COLOR, program -> {
                    shader = program;
                    releaseModels();
                    failed = false;
                }));
        ClientPlayNetworking.registerGlobalReceiver(BeltCatalogueSync.LunarDebris.ID, (snapshot, ctx) -> {
            var world = ctx.client().world;
            if (world == null || !world.getRegistryKey().getValue().equals(snapshot.world())) return;
            if (world != source) clear();
            source = world;
            LUNAR.accept(world, snapshot);
        });
        ClientPlayNetworking.registerGlobalReceiver(BeltCatalogueSync.Snapshot.ID, (snapshot, ctx) -> {
            var world = ctx.client().world;
            if (world == null || !world.getRegistryKey().getValue().equals(snapshot.world())) return;
            if (world != source) clear();
            source = world;
            tracks = snapshot.contacts();
            HANDED_OFF.removeIf(id -> tracks.stream().noneMatch(track -> track.id().equals(id)) && parts.stream().noneMatch(part -> part.id().equals(id)));
            // An entity may have arrived before its first catalogue. Later arrivals use ENTITY_LOAD below.
            for (var track : tracks) {
                if (BodySpatialIndex.find(world, track.id()).isPresent()) HANDED_OFF.add(track.id());
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(BeltCatalogueSync.StationPose.ID, (snapshot, ctx) -> {
            if (source != null && ctx.client().world == source && source.getRegistryKey().getValue().equals(snapshot.world())) {
                station = snapshot.frame();
                parts = snapshot.physical();
                unpowered = snapshot.unpowered();
                status=snapshot.signal();
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(BeltCatalogueSync.StationStrike.ID, (event, ctx) -> {
            if (source != null && ctx.client().world == source && source.getRegistryKey().getValue().equals(event.world())) strike = event;
        });
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (world == source && entity instanceof BlockBodyEntity) LUNAR.physical(entity.getUuid());
            if (world == source && entity instanceof BlockBodyEntity &&
                    tracks.stream().anyMatch(track -> track.id().equals(entity.getUuid()))) HANDED_OFF.add(entity.getUuid());
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity,world)->{
            if(world==source && entity instanceof BlockBodyEntity)HANDED_OFF.remove(entity.getUuid());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> releaseModels());
    }

    private static int meshSlot(BeltContact track) {
        if (track.member() == 0) return track.sector().ordinal();
        var fragment=CitadelFragment.find(track.sector(),track.member());
        if (fragment!=null)return fragment.mesh();
        if (track.member() <= BeltArcMember.COUNT) return SECTORS + BeltArcMember.geometryVariant(track.sector(), track.member());
        // Repeated decks share a design, while each of the four districts has a distinct grid.
        return SECTORS + track.sector().geometryPrototype(track.member()) - 1;
    }

    private static boolean physical(UUID id){
        for(var part:parts)if(part.id().equals(id))return true;
        return false;
    }

    private static void clear() {
        source = null;
        LUNAR.clear();
        tracks = List.of();
        station = Optional.empty();
        parts = List.of();
        unpowered=0;
        status=StationSignal.UNKNOWN;
        strike = null;
        visible.clear();
        HANDED_OFF.clear();
        failed = false;
    }

    private static void releaseModels() {
        pending = null;
        BeltStrikeRenderer.release();
        LUNAR.release();
        for (int i = 0; i < MODELS.length; i++) {
            if (MODELS[i] != null) MODELS[i].close();
            MODELS[i] = null;
        }
    }

    /** Invoked after the lunar silhouette, before the voxel LOD and real opaque terrain. */
    public static void draw(Matrix4f view, Matrix4f projection, float delta, Camera camera, float exposure) {
        var client = MinecraftClient.getInstance();
        var world = client.world;
        if (world == null || world != source || (tracks.isEmpty() && parts.isEmpty() && strike == null && !LUNAR.active()) || shader == null || failed || !(exposure > 0)) return;
        Vec3d eye = camera.getPos();
        Box lunarBox = LunarCelestialRenderer.scaledMoon(world);
        boolean scaled = lunarBox != null;
        boolean archon = !scaled && ContinuumAltitudeProfile.hasCubicMoon(world);
        double height = archon ? -ArchonMoon.surfaceDepth(eye.x, eye.y, eye.z) : 0;
        // Actual regolith can lie inside the macro sphere. A pilot on the floor of a surface depression
        // still sees outward tracks. Local blocks occlude the near horizon at that site.
        if (archon && height < -ArchonMoon.MAX_RELIEF) return;
        if (!archon && lunarBox == null) {
            lunarBox = LunarCelestialRenderer.bounds(world);
            if (lunarBox == null) return;
        }
        if (lunarBox != null && lunarBox.contains(eye)) {
            if (!scaled) return;
            // A pilot in a crater still sees the belt above the local rock.
            lunarBox = lunarBox.contract(ArchonMoon.MAX_RELIEF);
            if (lunarBox.contains(eye)) return;
        }

        double tick = world.getTime() + (double) delta;
        float beamLight = strike == null ? 0 : strike.lightAt(tick);
        if (strike != null && tick >= (double)strike.event().firedAt() + BeltCatalogueSync.StationStrike.LIGHT_TICKS) strike = null;
        var vp = new Matrix4f(projection).mul(view);
        var clip = new Vector4f();
        double marginScale = 1 + Math.max(Math.abs(projection.m00()), Math.abs(projection.m11()));
        double focalPixels = .5 * client.getWindow().getFramebufferHeight() * Math.abs(projection.m11());
        visible.clear();
        LUNAR.collect(world, tick, eye, vp, marginScale, focalPixels, BeltCatalogueRenderer::lunarFragment);
        // The two receipts may arrive on different frames. Never draw the
        // old polar orbit for even one frame while waiting for the Halo datum.
        boolean awaitingHalo=station.isEmpty() && EarthHalo.scaleOf(world)!=null;
        for(int i=0;i<tracks.size()+parts.size();i++){
            var part=i<tracks.size()?null:parts.get(i-tracks.size());
            var track=part==null?tracks.get(i):null;
            if(part==null){
                if(awaitingHalo || HANDED_OFF.contains(track.id()))continue;
                // Snapshot and pose arrive as separate payloads. Give the physical
                // receipt priority during their one-packet overlap.
                if(physical(track.id()))continue;
            }else if(BodySpatialIndex.find(world,part.id()).isPresent())continue;
            var pose=part==null?track.poseAt(tick,station):part.frame().sample(tick);
            var offset = pose.centre().subtract(eye);
            // The wing's grid origin sits at its weld, not in the middle of its hull.
            // Use the rotated envelope of the actual design. Pending meshes get a conservative
            // prefetch radius. Only test lateral planes as the belt extends beyond vanilla depth.
            int mesh=part==null?meshSlot(track):part.ruinMesh()>=0?part.ruinMesh():part.member()<=0?STATION_SLOTS-2-part.member():
                    SECTORS+OrbitalBeltSector.LASER_DOCK.geometryPrototype(part.member())-1;
            var model = MODELS[mesh];
            if (model != null) {
                var shift = pose.rotation().rotate(model.centre());
                offset = offset.add(shift.x(), shift.y(), shift.z());
            }
            vp.transform(clip.set((float)offset.x, (float)offset.y, (float)offset.z, 1));
            double margin = marginScale * (model == null ? 230 : model.radius());
            if (Math.abs(clip.x) > clip.w + margin || Math.abs(clip.y) > clip.w + margin) continue;
            visible.add(new Draw(mesh, track, part, pose, offset.lengthSquared(), clip.w));
        }
        if (visible.isEmpty() && !LUNAR.hasGlints() && beamLight <= 0) return;
        visible.sort(Comparator.comparingDouble(Draw::distanceSquared).reversed());
        try (var state = new LunarCelestialRenderer.DrawState()) {
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            var shape = archon ? LunarLighting.archon(eye.y, LunarLighting.square())
                    : LunarLighting.project(lunarBox, eye.y, LunarLighting.square());
            boolean clipped = shape.clipSphere() && shape.clipsBox();
            var earth=shader.getUniform("EarthEye");
            if(earth!=null) {
                var planet=PlanetScale.of(world);
                if(planet==null) earth.set(0f,0f,0f,0f);
                else earth.set((float)eye.x,(float)(eye.y-planet.earthCenterY()),(float)eye.z,(float)planet.earthRadius());
            }
            shader.getUniform("ClipLunarSphere").set(clipped ? 1 : 0);
            if (!archon || clipped) {
                var centre = archon ? new Vec3d(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y, ArchonMoon.CENTER_Z)
                        : lunarBox.getCenter();
                double h = shape.halfXZ(), v = shape.halfY();
                lunarBox = new Box(centre.x-h, centre.y-v, centre.z-h, centre.x+h, centre.y+v, centre.z+h);
                if (shape.clipSphere()) {
                    var offset = centre.subtract(eye);
                    shader.getUniform("MoonDelta").set((float)offset.x, (float)offset.y, (float)offset.z);
                    shader.getUniform("MoonGap").set((float)(offset.lengthSquared() - shape.radius()*shape.radius()));
                } else shader.getUniform("MoonGap").set(-1f);
                shader.getUniform("LegacyMin").set((float)(lunarBox.minX-eye.x), (float)(lunarBox.minY-eye.y), (float)(lunarBox.minZ-eye.z));
                shader.getUniform("LegacyMax").set((float)(lunarBox.maxX-eye.x), (float)(lunarBox.maxY-eye.y), (float)(lunarBox.maxZ-eye.z));
            } else {
                shader.getUniform("MoonDelta").set((float) (ArchonMoon.CENTER_X - eye.x),
                        (float) (ArchonMoon.CENTER_Y - eye.y), (float) (ArchonMoon.CENTER_Z - eye.z));
                // At/below the macro radius, place the tangent to the occulting sphere just below the eye.
                double horizonGap = Math.max(.001, height + (ArchonMoon.RADIUS - shape.radius()));
                shader.getUniform("MoonGap").set((float)(horizonGap * (2 * (ArchonMoon.RADIUS + height) - horizonGap)));
            }
            shader.getUniform("Exposure").set(exposure);
            LUNAR.drawGlints(view, projection, shader);
            double nearRange = client.options.getClampedViewDistance() * 16;
            if (pending != null && pending.data().isDone()) {
                MODELS[pending.slot()] = pending.data().join().upload();
                pending = null;
            }
            if (pending == null) {
                // The painter's order is far-to-near. Prepare the closest missing design first.
                for (int i = visible.size() - 1; i >= 0; i--) {
                    var item = visible.get(i);
                    if (MODELS[item.mesh()] != null) continue;
                    pending = new PendingModel(item.mesh(), CompletableFuture.supplyAsync(
                            () -> BeltBodyMesh.prepare(item.design()), WORKER));
                    break;
                }
            }
            for (var item : visible) {
                var model = MODELS[item.mesh()];
                if (model == null) continue;
                var buffer = model.select(item.clipW(), focalPixels);
                var pose = item.pose();
                var q = pose.rotation();
                var p = pose.centre();
                var transform = new Matrix4f().translation((float)(p.x - eye.x), (float)(p.y - eye.y), (float)(p.z - eye.z))
                        .rotate(new Quaternionf((float)q.x(), (float)q.y(), (float)q.z(), (float)q.w()));
                shader.getUniform("BodyTransform").set(transform);
                int member = item.mesh() >= STATION_SLOTS ? 0 : item.part()==null ? item.track().member() : item.part().member();
                int wing=member-OrbitalBeltSector.LASER_DOCK.maxMember()+3;
                boolean offline=OrbitalBeltSector.isWing(member) && (unpowered&(1<<wing))!=0;
                shader.getUniform("Exposure").set(offline ? .26f*exposure : exposure);
                shader.getUniform("HullSlices").set(item.part()==null?-1:item.part().occupied());
                shader.getUniform("WingAxis").set(OrbitalBeltSector.isWing(member)?1:0);
                double depthRange = nearRange + model.radius();
                boolean near = item.distanceSquared() < depthRange * depthRange;
                shader.getUniform("NearObject").set(near ? 1 : 0);
                RenderSystem.depthMask(near);
                buffer.bind();
                buffer.draw(view, projection, shader);
            }
            shader.getUniform("Exposure").set(exposure);
            shader.getUniform("HullSlices").set(-1);
            if (beamLight > 0) BeltStrikeRenderer.draw(strike, beamLight, eye, view, projection, shader);
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            releaseModels();
            DiagProblems.record("sky", "Orbital belt mesh unavailable: " + failure);
        }
    }
}
