package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingPose;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.contraption.boarding.PassengerFrame;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.planet.OrbitalObjectGeometry;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.network.ServerPlayerEntity;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import net.minecraft.world.GameMode;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;

import java.util.ArrayList;
import java.util.HashMap;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Continuum orbit tracks transfer to persistent physical bodies on an admitted local approach. */
public final class AsteroidOrbitSystem {
    private static final String SAVE_KEY = "drmd_continuum_asteroid";
    private static final int ACTIVATION_DISTANCE = 64;
    private static final int ATTEMPT_INTERVAL = 20;
    private static final int SIZE_X = 12, SIZE_Y = 8, SIZE_Z = 8;
    private static final Vec3 LOCAL_CENTRE = new Vec3(SIZE_X / 2.0, SIZE_Y / 2.0, SIZE_Z / 2.0);
    // Bounds all rotated points and the next tick's motion, with a one-block collision-query halo.
    private static final double SPAWN_REACH = LOCAL_CENTRE.length() + 1.2;

    private enum Admission { WAITING_FOR_PLAYER, WAITING_FOR_FULL_VOLUME, INTERSECTION, READY }

    private static final List<OrbitalBeltSector> BELT = List.of(OrbitalBeltSector.values());

    private static final Map<ServerWorld, BeltCatalogue> CATALOGUES = new WeakHashMap<>();

    public record BeltStationFrame(long worldTick, AsteroidOrbitRecord.Pose pose) {
        public BeltStationFrame {
            Objects.requireNonNull(pose);
            var q = pose.rotation();
            double norm = q.x()*q.x() + q.y()*q.y() + q.z()*q.z() + q.w()*q.w();
            if (!Double.isFinite(norm) || Math.abs(norm - 1) > .001 || !Double.isFinite(pose.centre().lengthSquared())
                    || !Double.isFinite(pose.velocity().lengthSquared()) || !Double.isFinite(pose.angularVelocity().lengthSquared())) {
                throw new IllegalArgumentException("Invalid station pose");
            }
        }

        public AsteroidOrbitRecord.Pose sample(double tick) {
            double seconds = worldTick == Long.MIN_VALUE || HaloFrame.fixed(this) ? 0 : MathHelper.clamp(tick - worldTick, 0, 5) / 20;
            if (seconds == 0) return pose;
            var spin = pose.angularVelocity();
            var q = pose.rotation();
            double rate = spin.length();
            if (rate > 1e-10) {
                var delta = com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions.rotationByRadians(
                        new Vec3(spin.x / rate, spin.y / rate, spin.z / rate), rate * seconds);
                q = com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions.hamiltonProduct(delta, q).normalized();
            }
            return new AsteroidOrbitRecord.Pose(pose.centre().add(pose.velocity().multiply(seconds)), q, pose.velocity(), spin);
        }
    }

    /** A distant client can advance this exact track using only server time and the cycle offset. */
    public record BeltContact(UUID id, OrbitalBeltSector sector, int member, int cycleOffset) {
        public BeltContact {
            Objects.requireNonNull(id);
            Objects.requireNonNull(sector);
            if (member < 0 || member > sector.maxMember() || cycleOffset < 0 || cycleOffset >= OrbitalBeltSector.CYCLE_TICKS) {
                throw new IllegalArgumentException("Invalid orbital belt contact");
            }
        }

        public AsteroidOrbitRecord.Pose poseAt(double worldTick) {
            return poseAt(worldTick, Optional.empty());
        }

        public AsteroidOrbitRecord.Pose poseAt(double worldTick, Optional<BeltStationFrame> stationFrame) {
            if (belongsToStation()) {
                var base = stationFrame.map(frame -> frame.sample(worldTick)).orElseGet(() -> sector.poseAt(cycleOffset, worldTick));
                if (OrbitalBeltSector.isWing(member)) return CitadelMount.ALL[member-CitadelMount.FIRST].pose(base);
                return member == 0 ? base : OrbitalStationPage.atOffset(base, OrbitalStationPage.offset(OrbitalStationPage.number(member)));
            }
            if (stationFrame.isPresent() && HaloFrame.fixed(stationFrame.get())) {
                return HaloFrame.wreck(stationFrame.get(),sector,member);
            }
            var node = sector.poseAt(cycleOffset, worldTick);
            return member == 0 ? node : BeltArcMember.pose(sector, node, member);
        }

        boolean isStation() { return member == 0 && sector == OrbitalBeltSector.LASER_DOCK; }

        boolean isRuin() {return member==0 ? !isStation() : CitadelFragment.find(sector,member)!=null;}

        boolean belongsToStation() {return isStation() || OrbitalStationPage.isPage(member) || OrbitalBeltSector.isWing(member);}

        Box bounds(AsteroidOrbitRecord.Pose pose) {
            if (OrbitalBeltSector.isWing(member)) return CitadelMount.bounds(pose);
            if (OrbitalStationPage.isPage(member)) return OrbitalStationPage.bounds(pose, OrbitalStationPage.number(member));
            if (member != 0) return BeltArcMember.occupiedBounds(sector, member, pose);
            if (isStation()) {
                // Both local grids must fit existing FULL cubes before either body is spawned.
                return OrbitalStationEngineering.spawnBounds(pose);
            }
            return CitadelRuin.bounds(sector,pose);
        }
    }

    private record BeltEntry(BeltContact contact, Saved saved) {}
    private record BeltCatalogue(List<BeltEntry> entries, Map<UUID, Saved> byId, UUID stationId, UUID engineeringId, List<UUID> stationPages, boolean halo) {
        static BeltCatalogue read(ServerWorld world) {
            var entries = new ArrayList<BeltEntry>();
            var byId = new HashMap<UUID, Saved>();
            long seed = world.getSeed();
            UUID stationId = null;
            var pages = new ArrayList<UUID>();
            boolean halo=EarthHalo.scaleOf(world)!=null;
            boolean pagedStation=true;

            for (var sector : BELT) {
                for (int member = 0; member <= sector.maxMember(); member++) {

                    if (member>BeltArcMember.COUNT && !pagedStation) continue;
                    var initial = sector.initial(seed);
                    String saveKey = "drmd_belt_" + sector.key;
                    if (member != 0) {
                        boolean stationPage = member>BeltArcMember.COUNT;
                        String role = stationPage ? "section" : "debris";
                        int number = stationPage ? OrbitalStationPage.number(member) : member;
                        UUID id = UUID.nameUUIDFromBytes((initial.id() + "/" + role + "/" + number).getBytes(StandardCharsets.UTF_8));
                        initial = new AsteroidOrbitRecord(id, seed, 0, AsteroidOrbitRecord.Phase.ORBITING);
                        saveKey += "_" + role + "_" + number;
                    }
                    var created = initial;
                    // Sector zero is real world terrain. The centre record owns
                    // the districts, not a second body or a moving sky image.
                    boolean centre = halo && sector==OrbitalBeltSector.LASER_DOCK && member==0;
                    var state = centre ? haloSaved(world,created) : saved(world, saveKey, () -> created, false);
                    var record = state.record;
                    var contact = new BeltContact(record.id(), sector, member, Math.floorMod(record.shapeSeed(), OrbitalBeltSector.CYCLE_TICKS));
                    if (!centre) entries.add(new BeltEntry(contact, state));
                    byId.put(record.id(), state);
                    if (contact.isStation()) {
                        stationId = record.id();
                        if(halo) state.station.frame=HaloFrame.at(world);
                        else pagedStation = record.phase() == AsteroidOrbitRecord.Phase.ORBITING || state.station.started;
                        pages.add(record.id());
                    } else if (member>BeltArcMember.COUNT) pages.add(record.id());
                }
            }
            return new BeltCatalogue(List.copyOf(entries), Map.copyOf(byId), Objects.requireNonNull(stationId), OrbitalStationEngineering.sectionId(stationId), List.copyOf(pages), halo);
        }
    }

    public static List<BeltContact> distantBelt(ServerWorld world) {
        if (!world.getServer().isOnThread() || !eligible(world)) return List.of();
        return catalogue(world).entries.stream().filter(entry -> entry.saved.record.phase() == AsteroidOrbitRecord.Phase.ORBITING)
                .map(BeltEntry::contact).toList();
    }

    public static Optional<BeltStationFrame> distantStationFrame(ServerWorld world) {
        if (!world.getServer().isOnThread() || !eligible(world)) return Optional.empty();
        var c = catalogue(world);
        return Optional.ofNullable(c.byId.get(c.stationId).station.frame);
    }

    public static List<StationTrace> physicalStation(ServerWorld world){
        if(!world.getServer().isOnThread()||!eligible(world))return List.of();
        var c=catalogue(world);
        var parts=new ArrayList<StationTrace>();
        for(var e:c.entries){
            var contact=e.contact;
            if(!contact.belongsToStation() && !(contact.isRuin() && e.saved.ruinDesign))continue;
            if(e.saved.record.phase()==AsteroidOrbitRecord.Phase.PHYSICAL && e.saved.part!=null)
                parts.add(new StationTrace(contact.id,contact.isRuin()?StationTrace.ruinMember(contact.sector,contact.member):contact.member,e.saved.part,e.saved.hull.occupied));
            if(contact.isStation() && e.saved.engineering!=null)
                parts.add(new StationTrace(c.engineeringId,StationTrace.ENGINEERING,e.saved.engineering,e.saved.galleryHull.occupied));
        }
        return parts;
    }

    public static int disconnectedWings(ServerWorld world){
        if(!world.getServer().isOnThread()||!eligible(world))return 0;
        var c=catalogue(world);
        return c.byId.get(c.stationId).station.powerLoss();
    }

    /** The terminal and the route planner refer to the same real berth. */
    public static Text babelPass(ServerWorld world) {
        if(!world.getServer().isOnThread() || !eligible(world) || EarthHalo.scaleOf(world)==null)
            return Text.translatable("citadel.drmd.pass.unavailable");
        var port=EarthHalo.destination(world,0);
        return Text.translatable("citadel.drmd.halo.link",stationSignal(world).label(),port.toShortString());
    }

    public static StationSignal stationSignal(ServerWorld world) {
        if (!world.getServer().isOnThread() || !eligible(world)) return StationSignal.UNKNOWN;
        if(EarthHalo.scaleOf(world)!=null) return authority(world).station.signal();
        var c = catalogue(world);
        var dock = c.byId.get(c.stationId);
        var phase = dock.record.phase();
        var reading = dock.reading;
        boolean welded = false;
        if (phase == AsteroidOrbitRecord.Phase.PHYSICAL) {
            reading = reading.observe(StationSignal.dock(BodySpatialIndex.find(world, c.stationId).orElse(null)),
                    StationSignal.gallery(BodySpatialIndex.find(world, c.engineeringId).orElse(null)));
            welded = OrbitalStationLaser.welded(world, c.stationId, c.engineeringId);
        }
        return reading.resolve(phase, dock.station.gridOnline(), welded);
    }

    static Saved authority(ServerWorld world) {
        var c=catalogue(world);
        return c.byId.get(c.stationId);
    }

    /** This hook runs only for the existing lever interaction. Ordinary switches
     * outside the four authored physical assemblies retain vanilla handling. */
    public static boolean useTerminal(ServerPlayerEntity player, BlockBodyEntity body, BlockPos local) {
        boolean passage=CitadelWing.passageSwitch(body,local);
        if (!passage && (!local.equals(CitadelWing.switchPos(0)) || !player.getMainHandStack().isOf(ModWorldBlocks.MECHANISM_WRENCH)))
            return false;
        var world=player.getServerWorld();
        if (!world.getServer().isOnThread() || body.getWorld()!=world || !eligible(world)) return false;
        var c=catalogue(world);
        int wing=c.stationPages.indexOf(body.getUuid())-OrbitalStationPage.COUNT-1;
        if (wing<0 || wing>=4) return false;
        var mode=player.interactionManager.getGameMode();
        if (!player.isAlive() || player.hasVehicle() || body.isRemoved() || player.isRemoved()
                || mode!=GameMode.CREATIVE && mode!=GameMode.SURVIVAL
                || BodySpatialIndex.find(world,body.getUuid()).orElse(null)!=body) return true;
        var hit=BodyBlockInteraction.target(player,player.getEyePos(),BodyBlockInteraction.viewDirection(player),
                Math.min(16,player.getBlockInteractionRange())).orElse(null);
        if(hit==null || hit.body()!=body || !hit.hit().localBlock().equals(local)
                || hit.hit().revision()!=body.shapeRevision())return true;
        var actual=hit.hit().worldPoint();
        if(!world.canPlayerModifyAt(player,BlockPos.ofFloored(actual.x(),actual.y(),actual.z())))return true;
        var dock=c.byId.get(c.stationId);
        if (!dock.station.started || c.byId.get(body.getUuid()).record.phase()!=AsteroidOrbitRecord.Phase.PHYSICAL)
            return true;
        if (passage) dock.station.usePassage(player,body,wing,local);
        else dock.station.access(player,body,wing,()->readArchive(world,c,player,
                BlockPos.ofFloored(body.localToWorld(Vec3d.ofCenter(local)))));
        dock.markDirty();
        return true;
    }

    /** Read the same tracks as the map, never load or restart an absent physical body. */
    private static void readArchive(ServerWorld world, BeltCatalogue c, ServerPlayerEntity player, BlockPos panel) {
        var sites = new java.util.EnumMap<OrbitalBeltSector,BlockPos>(OrbitalBeltSector.class);
        if(!c.halo) {
            var frame=Optional.ofNullable(c.byId.get(c.stationId).station.frame);
            for(var e:c.entries) {
                if(e.contact.member!=0)continue;
                var source=Text.translatable("citadel.drmd.site."+e.contact.sector.key);
                var point=switch(e.saved.record.phase()) {
                    case ORBITING -> e.contact.poseAt(world.getTime(),frame).centre();
                    case PHYSICAL -> BodySpatialIndex.find(world,e.contact.id).map(body->body.localToWorld(Vec3d.ZERO))
                            .orElseGet(()->e.saved.part!=null?e.saved.part.pose().centre():e.saved.lastSeen);
                    case DESTROYED -> null;
                };
                if(point!=null)sites.put(e.contact.sector,BlockPos.ofFloored(point));
                var location=point!=null?Text.literal(coords(point)):Text.translatable(
                        e.saved.record.phase()==AsteroidOrbitRecord.Phase.DESTROYED?"citadel.drmd.state.destroyed":"citadel.drmd.unknown");
                player.sendMessage(Text.translatable("citadel.drmd.track",source,location),false);
            }
        } else for(var sector:BELT) {
            var source=Text.translatable("citadel.drmd.site."+sector.key);
            var point=EarthHalo.destination(world,sector.ordinal());
            sites.put(sector,point);
            player.sendMessage(Text.translatable("citadel.drmd.track",source,point.toShortString()),false);
        }
        com.terminaldetector.drmd.world.enclave.EnclaveArchive.inspect(player,panel,
                sites.get(OrbitalBeltSector.BROKEN_SPINDLE),sites.get(OrbitalBeltSector.SHEARED_GALLERY),
                sites.get(OrbitalBeltSector.RELAY_SHELTER),sites.get(OrbitalBeltSector.LASER_DOCK));
    }

    private static void sampleStation(ServerWorld world,BeltCatalogue c){
        for(var e:c.entries){
            if((!e.contact.belongsToStation() && !(e.contact.isRuin() && e.saved.ruinDesign))||e.saved.record.phase()!=AsteroidOrbitRecord.Phase.PHYSICAL)continue;
            var body=BodySpatialIndex.find(world,e.contact.id).orElse(null);
            if (body!=null && e.contact.member==0 && e.contact.sector==OrbitalBeltSector.RELAY_SHELTER)
                CitadelRuin.relayGravity(body);
            if (e.contact.isStation() && body != null) e.saved.remember(StationSignal.dock(body), StationSignal.UNKNOWN);
            if(body!=null&&e.saved.hull.update(body,OrbitalBeltSector.isWing(e.contact.member)))e.saved.markDirty();
            e.saved.trace(false,body==null?StationTrace.freeze(e.saved.part):StationTrace.sample(body,world.getTime()));
        }
        if(c.halo)return;
        var dock=c.byId.get(c.stationId);
        if(dock.record.phase()!=AsteroidOrbitRecord.Phase.ORBITING){
            var body=BodySpatialIndex.find(world,c.engineeringId).orElse(null);
            if (body != null) dock.remember(StationSignal.UNKNOWN, StationSignal.gallery(body));
            if(body!=null&&dock.galleryHull.update(body,false))dock.markDirty();
            dock.trace(true,body==null?StationTrace.freeze(dock.engineering):StationTrace.sample(body,world.getTime()));
        }
    }

    public record BeltStrike(long cycle, long firedAt, Vec3d origin, Vec3d end) {}

    public static Optional<BeltStrike> distantStrike(ServerWorld world) {
        if (!world.getServer().isOnThread() || !eligible(world)) return Optional.empty();
        var c = catalogue(world);
        return c.byId.get(c.stationId).station.laser.visibleStrike(world.getTime());
    }

    private static BeltCatalogue catalogue(ServerWorld world) {
        return CATALOGUES.computeIfAbsent(world, BeltCatalogue::read);
    }

    private static final Vec3 GRID_ORIGIN = new Vec3(0, 0, 0);

    private AsteroidOrbitSystem() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(AsteroidOrbitSystem::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> observe(entity, world, false));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> observe(entity, world, true));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                CommandManager.literal("drmdasteroid").then(CommandManager.literal("status")
                        .executes(context -> status(context.getSource())))));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                CommandManager.literal("drmdbelt").then(CommandManager.literal("status")
                        .executes(context -> beltStatus(context.getSource(), false)))
                        .then(CommandManager.literal("debris").executes(context -> beltStatus(context.getSource(), true)))
                        .then(CommandManager.literal("station").executes(context -> stationStatus(context.getSource())))));
    }

    private static boolean eligible(ServerWorld world) {
        return ContinuumAltitudeProfile.applies(world)
                && CubicAvailability.backend(world) == CubicAvailability.Backend.NATIVE_CUBIC;
    }

    private static void tick(ServerWorld world) {
        if (world.getTime() % 5 != 0 || !eligible(world)) return;
        var catalogue = catalogue(world);
        var station = catalogue.byId.get(catalogue.stationId);
        sampleStation(world,catalogue);
        if (world.getTime()%ATTEMPT_INTERVAL==0 && station.station.updateWelds(world, catalogue.stationId,
                catalogue.halo?null:catalogue.engineeringId, catalogue.stationPages)) station.markDirty();
        if (!catalogue.halo && station.station.sample(world, catalogue.stationPages)) station.markDirty();
        if(station.station.updateDistricts(world,catalogue.stationPages,
            id->catalogue.byId.get(id).record.phase()==AsteroidOrbitRecord.Phase.DESTROYED))station.markDirty();
        if (!catalogue.halo && station.station.laser.tick(world, catalogue.stationId, catalogue.engineeringId, world.getTime(), station.station.gridOnline(),
                station.record.phase() == AsteroidOrbitRecord.Phase.ORBITING ? () -> {
                    var frame = station.station.frame;
                    return frame == null ? OrbitalBeltSector.LASER_DOCK.poseAt(station.record, world.getTime()) : frame.sample(world.getTime());
                } : null)) station.markDirty();
        if (world.getTime() % ATTEMPT_INTERVAL != 0) return;
        if (world.getPlayers().isEmpty()) return;
        var saved = saved(world);
        if (orbiting(world, saved)) {
            var pose = saved.record.poseAt(world.getTime());
            if (nearby(world, pose.centre()) && approach(world, saved, pose, LOCAL_CENTRE,
                    new Box(pose.centre(), pose.centre()).expand(SPAWN_REACH), () -> blueprint(saved.record.shapeSeed()), null)) return;
        }
        // Fragments and the spine are all close to the equatorial plane.
        if (catalogue.halo) {
            double deck=EarthHalo.deckY(world);
            if (world.getPlayers().stream().noneMatch(p -> Math.abs(p.getY()-deck)<256)) return;
        } else {
            BodySpatialIndex.find(world, catalogue.engineeringId).ifPresent(OrbitalStationEngineering::updateGravity);
            if (station.station.frame == null && world.getPlayers().stream().noneMatch(p ->
                    OrbitalBeltSector.withinActivationBand(p.getY(), ACTIVATION_DISTANCE + OrbitalStationPage.HEIGHT))) return;
        }
        for (var entry : catalogue.entries) {
            if (entry.saved.record.phase() != AsteroidOrbitRecord.Phase.ORBITING) continue;
            var target = entry.contact;
            var pose = target.poseAt(world.getTime(), Optional.ofNullable(station.station.frame));
            if(!inRange(world,target,pose))continue;
            if(!orbiting(world,entry.saved))continue;
            if (approach(world, entry.saved, pose, GRID_ORIGIN, target.bounds(pose),
                    () -> target.member == 0 ? target.sector.boardingModule() : target.sector.orbitalGeometry(target.member),
                    target)) {
                if (entry.saved.record.phase() == AsteroidOrbitRecord.Phase.PHYSICAL && target.belongsToStation()) {
                    station.station.started = true;
                    if (!catalogue.halo) station.station.sample(world, catalogue.stationPages);
                    station.station.updateWelds(world, catalogue.stationId, catalogue.halo?null:catalogue.engineeringId, catalogue.stationPages);
                    station.markDirty();
                }
                return;
            }
        }
    }

    private static boolean orbiting(ServerWorld world, Saved saved) {
        if (saved.record.phase() != AsteroidOrbitRecord.Phase.ORBITING) return false;
        if (loaded(world, saved.record).isPresent()) {
            saved.transition(AsteroidOrbitRecord.Phase.PHYSICAL);
            return false;
        }
        return true;
    }

    private static boolean approach(ServerWorld world, Saved saved, AsteroidOrbitRecord.Pose pose, Vec3 localCentre,
                                    Box bounds, Supplier<List<BlockBodyEntity.Cell>> cells, BeltContact contact) {
        if (regionAdmission(world, bounds, pose, contact) != Admission.READY) return false;
        var rotatedCentre = pose.rotation().rotate(localCentre);
        var offset = new Vec3d(rotatedCentre.x(), rotatedCentre.y(), rotatedCentre.z());
        // The existing factory takes local-grid origin velocity and derives the COM velocity.
        BlockBodyEntity body = null;
        try {
            boolean keel=contact!=null && contact.belongsToStation() && OrbitalStationPage.number(contact.member)==1
                    && EarthHalo.scaleOf(world)!=null;
            var grid=cells.get();
            body = BlockBodyEntity.createLocal(world, keel?HaloFrame.keelCells(grid):grid, pose.centre().subtract(offset),
                    pose.rotation(), pose.velocity().subtract(pose.angularVelocity().crossProduct(offset)),
                    pose.angularVelocity(), saved.record.id());
            if(keel) HaloFrame.berth(world,body);
            if(contact!=null && contact.isStation()){
                var gallery=OrbitalStationEngineering.attach(world,body);
                saved.trace(true,StationTrace.sample(gallery,world.getTime()));
            }
            if(contact!=null && (contact.belongsToStation() || contact.isRuin())) {
                saved.ruinDesign=contact.isRuin();
                saved.trace(false,StationTrace.sample(body,world.getTime()));
            }
        } catch (IllegalStateException | IllegalArgumentException failure) {
            if (body != null) {
                body.discard();
                saved.transition(AsteroidOrbitRecord.Phase.ORBITING); // Loading/unloading callbacks observed this attempted transaction.
            }
            if (!saved.spawnRejected) DescentMod.LOGGER.warn("Could not materialize Continuum orbital body {}", saved.record.id(), failure);
            saved.spawnRejected = true;
            return true;
        }
        saved.transition(AsteroidOrbitRecord.Phase.PHYSICAL);
        return true;
    }

    private static boolean inRange(ServerWorld world, BeltContact target, AsteroidOrbitRecord.Pose pose) {
        if (target!=null && target.isRuin()) {
            int range = ACTIVATION_DISTANCE + OrbitalBeltSector.ADMISSION_REACH;
            return world.getPlayers().stream().anyMatch(p -> p.isAlive() && !p.isSpectator()
                    && p.squaredDistanceTo(pose.centre()) <= range*range);
        }
        return nearby(world,pose.centre()) || target!=null && OrbitalBeltSector.isWing(target.member)
                && nearby(world,OrbitalStationPage.atOffset(pose,new BlockPos(65,0,0)).centre());
    }

    private static boolean nearby(ServerWorld world, Vec3d origin) {
        return world.getPlayers().stream().anyMatch(player -> player.isAlive() && !player.isSpectator()
                && player.getPos().squaredDistanceTo(origin) <= ACTIVATION_DISTANCE * ACTIVATION_DISTANCE);
    }

    /** Lunar debris shares the orbital admission gate. No terrain samples
     * until all cubes including the one-block neighbour halo are FULL. */
    public static boolean debrisVolumeReady(ServerWorld world, AsteroidOrbitRecord.Pose pose, double reach) {
        if (!world.getServer().isOnThread() || !Double.isFinite(reach) || reach<=0 || reach>32) return false;
        var bounds=new Box(pose.centre(),pose.centre()).expand(reach);
        return bounds.minY>=world.getBottomY() && bounds.maxY<world.getTopY()
                && regionAdmission(world,bounds,pose,null)==Admission.READY;
    }

    private static Admission regionAdmission(ServerWorld world, Box bounds, AsteroidOrbitRecord.Pose pose, BeltContact target) {
        if (!world.getWorldBorder().contains(bounds)) return Admission.INTERSECTION;
        var access = WorldAccess.of(world);
        var min = D6ChunkPos.ofBlock(MathHelper.floor(bounds.minX), MathHelper.floor(bounds.minY), MathHelper.floor(bounds.minZ));
        var max = D6ChunkPos.ofBlock(MathHelper.floor(bounds.maxX), MathHelper.floor(bounds.maxY), MathHelper.floor(bounds.maxZ));
        for (int x = min.x(); x <= max.x(); x++) {
            for (int y = min.y(); y <= max.y(); y++) {
                for (int z = min.z(); z <= max.z(); z++) {
                    if (!access.isVolumeAvailable(new D6ChunkPos(x, y, z))) return Admission.WAITING_FOR_FULL_VOLUME;
                }
            }
        }
        List<BlockBodyEntity.Cell> grid = null;
        for (var other : BodySpatialIndex.otherEntities(world, null, bounds, entity -> !entity.isSpectator())) {
            if (other instanceof ServerPlayerEntity player && target!=null
                    && (target.belongsToStation() || target.isRuin())) {
                // A dock can be entered before the last cube becomes available.
                // The padded envelope is not a wall around an empty service bay.
                if (grid==null) grid=target.sector.orbitalGeometry(target.member);
                if (obstructsBoarding(pose,grid,player)) return Admission.INTERSECTION;
                continue;
            }
            if (!(other instanceof BlockBodyEntity body) || target == null || !target.belongsToStation()) {
                return Admission.INTERSECTION;
            }
            var catalogue = catalogue(world);
            if (!catalogue.stationPages.contains(body.getUuid()) && (catalogue.halo || !catalogue.engineeringId.equals(body.getUuid()))) return Admission.INTERSECTION;
            // Padded bounds overlap at a legitimate weld. Refuse actual material penetration, including player additions.
            if (grid == null) grid = target.sector.orbitalGeometry(target.member);
            if (stationIntersects(pose, grid, body)) return Admission.INTERSECTION;
        }
        // The outboard freight shaft touches the keel. Its two-block
        // admission margin may overlap the keel but its material must not.
        var terrain=bounds;
        if(target!=null && target.belongsToStation() && OrbitalStationPage.number(target.member)==1 && EarthHalo.scaleOf(world)!=null)
            terrain=new Box(pose.centre().x,bounds.minY,bounds.minZ,bounds.maxX,bounds.maxY,bounds.maxZ);
        if (world.getBlockCollisions(null, terrain).iterator().hasNext()) return Admission.INTERSECTION;
        return Admission.READY;
    }

    /** Transform the rider once instead of transforming thousands of hull cells.
     * Include the relative displacement over handoff and the next physical tick. */
    static boolean obstructsBoarding(AsteroidOrbitRecord.Pose pose, List<BlockBodyEntity.Cell> cells, ServerPlayerEntity player) {
        var inverse=pose.rotation().inverse();
        var localFeet=inverse.rotate(BoardingSystem.pure(player.getPos().subtract(pose.centre())));
        var frame=ImmPtlQuaternions.hamiltonProduct(inverse,BoardingPose.frame(player)).normalized();
        var actor=PassengerFrame.box(localFeet,player.getWidth(),player.getHeight(),frame);
        var velocity=pose.velocity().add(pose.angularVelocity().crossProduct(player.getPos().subtract(pose.centre())));
        var travel=inverse.rotate(BoardingSystem.pure(player.getVelocity().subtract(velocity.multiply(.05))));
        var envelope=actor.bounds();
        var min=envelope.min();
        var max=envelope.max();
        double x0=min.x()+Math.min(0,travel.x()), x1=max.x()+Math.max(0,travel.x());
        double y0=min.y()+Math.min(0,travel.y()), y1=max.y()+Math.max(0,travel.y());
        double z0=min.z()+Math.min(0,travel.z()), z1=max.z()+Math.max(0,travel.z());
        var half=new Vec3(.5,.5,.5);
        for (var cell:cells) {
            var pos=cell.pos();
            int x=pos.getX(),y=pos.getY(),z=pos.getZ();
            if (x+1<x0 || x>x1 || y+1<y0 || y>y1 || z+1<z0 || z>z1) continue;
            var block=new OrientedBox(new Vec3(x+.5,y+.5,z+.5),half,Quat.IDENTITY);
            if (actor.sweepInterior(block,travel,GRID_ORIGIN).isPresent()) return true;
        }
        return false;
    }

    static boolean stationIntersects(AsteroidOrbitRecord.Pose pose, List<BlockBodyEntity.Cell> grid, BlockBodyEntity other) {
        var centre = pose.centre();
        var origin = new Vec3(centre.x, centre.y, centre.z);
        var half = new Vec3(.5, .5, .5);
        var shape = other.collider().bounds().orElse(null);
        if (shape==null) return false;
        // Bring the existing assembly into the unopened district's grid once.
        // At a normal seam this leaves a handful of mount cells to test instead
        // of querying the other collision tree for every cell in a 12k wing.
        var inverse = pose.rotation().inverse();
        var bounds = OrientedBox.local(shape,inverse.rotate(other.massPosition().minus(origin)),
                other.localCentre(),ImmPtlQuaternions.hamiltonProduct(inverse,other.rotation())).bounds();
        var collision = other.collisionQuery();
        for (var cell : grid) {
            var p = cell.pos();
            int x=p.getX(), y=p.getY(), z=p.getZ();
            if (!bounds.intersects(x-1e-6,y-1e-6,z-1e-6,x+1.000001,y+1.000001,z+1.000001)) continue;
            var point = origin.plus(pose.rotation().rotate(new Vec3(p.getX()+.5, p.getY()+.5, p.getZ()+.5)));
            var voxel = new OrientedBox(point, half, pose.rotation());
            if (collision.contacts(voxel, 0).stream().anyMatch(hit -> hit.penetration() > 1e-6)) return true;
        }
        return false;
    }

    static List<BlockBodyEntity.Cell> blueprint(long seed) {
        return OrbitalObjectGeometry.cells(OrbitalObjectGeometry.Shape.ASTEROID, SIZE_X, SIZE_Y, SIZE_Z)
                .stream().map(voxel -> {
                    int x = Math.abs(2 * voxel.x() + 1 - SIZE_X);
                    int y = Math.abs(2 * voxel.y() + 1 - SIZE_Y);
                    int z = Math.abs(2 * voxel.z() + 1 - SIZE_Z);
                    long mix = seed ^ (x * 0x9E3779B9L) ^ (y * 0xC2B2AE35L) ^ (z * 0x85EBCA77L);
                    var material = ((mix ^ (mix >>> 11)) & 7) == 0 ? Blocks.COBBLESTONE : Blocks.STONE;
                    return new BlockBodyEntity.Cell(new BlockPos(voxel.x(), voxel.y(), voxel.z()), material.getDefaultState());
                }).toList();
    }

    private static Optional<BlockBodyEntity> loaded(ServerWorld world, AsteroidOrbitRecord record) {
        return BodySpatialIndex.find(world, record.id()).or(() -> world.getEntity(record.id()) instanceof BlockBodyEntity body
                && !body.isRemoved() ? Optional.of(body) : Optional.empty());
    }

    private static void observe(Entity entity, ServerWorld world, boolean unloading) {
        if (!(entity instanceof BlockBodyEntity body) || !eligible(world)) return;
        var c=catalogue(world);
        // An old physical dock may still exist in a player's save. It is
        // salvage now. Its later unload or destruction cannot mutate the Halo.
        if(c.halo && body.getUuid().equals(c.stationId))return;
        if(unloading){
            var why=entity.getRemovalReason();
            boolean engineering=!c.halo && body.getUuid().equals(c.engineeringId);
            var owner=c.byId.get(engineering?c.stationId:body.getUuid());
            int page=c.stationPages.indexOf(body.getUuid());
            if(owner!=null && (engineering||page>=0 || owner.ruinDesign)){
                if (engineering) owner.remember(StationSignal.UNKNOWN, why != null && why.shouldDestroy()
                        ? StationSignal.OFFLINE : StationSignal.gallery(body));
                else if (page == 0) owner.remember(StationSignal.dock(body), StationSignal.UNKNOWN);
                if((engineering?owner.galleryHull:owner.hull).update(body,page>OrbitalStationPage.COUNT))owner.markDirty();
                owner.trace(engineering,why!=null && why.shouldDestroy()?null:StationTrace.sample(body,Long.MIN_VALUE));
            }
            if (page>OrbitalStationPage.COUNT) {
                var dock=c.byId.get(c.stationId);
                if (dock.station.rememberPanel(page-OrbitalStationPage.COUNT-1,body)) dock.markDirty();
            }
            if(engineering)return;
        }
        var saved = saved(world);
        if (!saved.record.id().equals(entity.getUuid())) {
            saved = catalogue(world).byId.get(entity.getUuid());
            if (saved == null) return;
        }
        var reason = entity.getRemovalReason();
        if (unloading && reason != null && !reason.shouldDestroy()) {
            saved.lastSeen = body.physicsCentre();
            saved.markDirty();
        }
        if (unloading && reason != null && reason.shouldDestroy()) saved.transition(AsteroidOrbitRecord.Phase.DESTROYED);
        if (!unloading && saved.record.phase() == AsteroidOrbitRecord.Phase.ORBITING) {
            saved.transition(AsteroidOrbitRecord.Phase.PHYSICAL);
        }
    }

    private static int status(ServerCommandSource source) {
        var world = source.getWorld();
        if (!eligible(world)) {
            source.sendError(Text.literal("Moving asteroid requires the native cubic Ungravity Continuum Overworld."));
            return 0;
        }
        var saved = saved(world);
        var record = saved.record;
        var pose = record.phase() == AsteroidOrbitRecord.Phase.ORBITING ? record.poseAt(world.getTime()) : null;
        String state = describe(world, saved, pose, () -> new Box(pose.centre(), pose.centre()).expand(SPAWN_REACH), null);
        source.sendFeedback(() -> Text.literal("Asteroid " + record.id() + " " + state), false);
        return 1;
    }

    private static int beltStatus(ServerCommandSource source, boolean debris) {
        var world = source.getWorld();
        if (!eligible(world)) {
            source.sendError(Text.literal("Orbital belt requires the native cubic Ungravity Continuum Overworld."));
            return 0;
        }
        if (!debris && EarthHalo.scaleOf(world)!=null) return EarthHalo.locate(source);
        int count = 0;
        var catalogue = catalogue(world);
        var frame = Optional.ofNullable(catalogue.byId.get(catalogue.stationId).station.frame);
        for (var entry : catalogue.entries) {
            var target = entry.contact;
            if (target.member>BeltArcMember.COUNT || !catalogue.halo && (target.member!=0)!=debris) continue;
            var pose = entry.saved.record.phase() == AsteroidOrbitRecord.Phase.ORBITING ? target.poseAt(world.getTime(), frame) : null;
            String state = describe(world, entry.saved, pose, () -> target.bounds(pose), target);
            String label = target.sector.key + (debris ? "/" + target.member : "");
            source.sendFeedback(() -> Text.literal(label + " " + target.id + " " + state), false);
            count++;
        }
        return count;
    }

    private static int stationStatus(ServerCommandSource source) {
        var world = source.getWorld();
        if (!eligible(world)) return 0;
        var catalogue = catalogue(world);
        var dock = catalogue.byId.get(catalogue.stationId);
        if (catalogue.halo) {
            source.sendFeedback(() -> Text.translatable("citadel.drmd.halo.link",dock.station.signal().label(),
                    EarthHalo.destination(world,0).toShortString()).append(" · "+catalogue.stationId+" · "+dock.station.laser.status(world.getTime())),false);
            source.sendFeedback(() -> Text.translatable("citadel.drmd.halo.axis",HaloCitadel.core(world).toShortString(),
                    HaloCitadel.lens(world).toShortString()),false);
        } else {
            var joint = com.terminaldetector.drmd.world.contraption.BodyJointRegistry.get(world).find(OrbitalStationEngineering.weldId(catalogue.stationId));
            var engineering = BodySpatialIndex.find(world, catalogue.engineeringId);
            String state = dock.record.phase() == AsteroidOrbitRecord.Phase.ORBITING ? "ORBITING"
                    : joint.isPresent() ? "CONNECTED" : "NO_DOCK_WELD";
            String power = engineering.map(body -> body.passengerGravity().lengthSquared() > 0 ? "GRAVITY_ON" : "GRAVITY_OFF").orElse("SECTION_UNOBSERVED");
            source.sendFeedback(() -> Text.literal("engineering " + catalogue.engineeringId + " " + state + " " + power + " laser=" + dock.station.laser.status(world.getTime())), false);
        }
        for (var entry : catalogue.entries) {
            if (entry.contact.member <= BeltArcMember.COUNT) continue;
            int page = OrbitalStationPage.number(entry.contact.member);
            var pose = entry.saved.record.phase() == AsteroidOrbitRecord.Phase.ORBITING
                    ? entry.contact.poseAt(world.getTime(), Optional.ofNullable(dock.station.frame)) : null;
            String detail = describe(world, entry.saved, pose, () -> entry.contact.bounds(pose), entry.contact);
            String label=page<=OrbitalStationPage.COUNT?"section/"+page:
                "wing/"+CitadelMount.ALL[page-OrbitalStationPage.COUNT-1]+" "+dock.station.districtStatus(page-OrbitalStationPage.COUNT-1);
            source.sendFeedback(() -> Text.literal(label+" "+entry.contact.id+" "+detail),false);
            if (catalogue.halo && OrbitalBeltSector.isWing(entry.contact.member)) {
                int wing=page-OrbitalStationPage.COUNT-1;
                var panel=CitadelWing.switchPos(wing);
                var live=BodySpatialIndex.find(world,entry.contact.id).orElse(null);
                var point=live!=null?BlockPos.ofFloored(live.localToWorld(Vec3d.ofCenter(panel)))
                        :pose==null?null:HaloFrame.terminal(dock.station.frame,wing);
                if(point!=null)source.sendFeedback(()->Text.translatable("citadel.drmd.district."+wing)
                        .append(" · "+point.toShortString()),false);
            }
        }
        return 1;
    }

    private static String describe(ServerWorld world, Saved saved, AsteroidOrbitRecord.Pose analytic, Supplier<Box> bounds, BeltContact target) {
        return switch (saved.record.phase()) {
            case ORBITING -> (saved.spawnRejected ? "SPAWN_REJECTED" : inRange(world,target,analytic)
                    ? regionAdmission(world, bounds.get(), analytic, target).name() : Admission.WAITING_FOR_PLAYER.name())
                    + " at " + coords(analytic.centre());
            case DESTROYED -> "DESTROYED";
            case PHYSICAL -> loaded(world, saved.record).map(body -> (body.boardingMotionPaused() ? "PHYSICS_PAUSED" : "ACTIVE")
                    + " at " + coords(body.physicsCentre()) + ", blocks=" + body.cells().size())
                    .orElseGet(() -> saved.lastSeen == null ? "PHYSICAL_BODY_UNLOADED" : "PHYSICAL_BODY_UNLOADED last at " + coords(saved.lastSeen));
        };
    }

    private static String coords(Vec3d v) {
        return String.format(Locale.ROOT, "%.2f %.2f %.2f", v.x, v.y, v.z);
    }

    private static Saved saved(ServerWorld world) {
        return saved(world, SAVE_KEY, () -> AsteroidOrbitRecord.initial(world.getSeed(), world.getTime()), true);
    }

    private static Saved saved(ServerWorld world, String key, Supplier<AsteroidOrbitRecord> initial, boolean persistAtBirth) {
        var type = new PersistentState.Type<>(() -> {
            var state = new Saved(initial.get());
            state.setDirty(persistAtBirth); // Untouched belt tracks are identical in every replay of this seed.
            return state;
        }, Saved::read, null);
        return world.getPersistentStateManager().getOrCreate(type, key);
    }

    /** Use one canonical record. Upgrade the former fixed reactor tag in place,
     * importing district ownership and progress from the old dock only once.
     * The old files and player-edited physical grids are never deleted or reset. */
    private static Saved haloSaved(ServerWorld world,AsteroidOrbitRecord initial) {
        var manager=world.getPersistentStateManager();
        java.util.function.Function<NbtCompound,Saved> migrate=fixed->{
            var old=manager.get(new PersistentState.Type<>(()->new Saved(initial), Saved::read,null),
                    "drmd_belt_laser_dock");
            var merged=new Saved(initial);
            if(old!=null){
                var copy=new NbtCompound();
                old.station.write(copy);
                merged.station.read(copy);
            }
            var prior=old==null?StationSignal.UNKNOWN:
                    old.record.phase()==AsteroidOrbitRecord.Phase.DESTROYED?StationSignal.DESTROYED:old.reading.dock();
            merged.station.adoptHalo(fixed,prior);
            merged.markDirty();
            return merged;
        };
        return manager.getOrCreate(new PersistentState.Type<>(()->migrate.apply(new NbtCompound()),
                (tag,lookup)->tag.containsUuid("Identity")?Saved.read(tag,lookup):migrate.apply(tag),null),
                "drmd_halo_citadel");
    }

    static final class Saved extends PersistentState {
        private AsteroidOrbitRecord record;
        private boolean spawnRejected;
        // A legacy physical dock or gallery was built from a different grid.
        // Do not project a new hull or run a new relay over a player's old save.
        private boolean ruinDesign;
        private Vec3d lastSeen;
        private BeltStationFrame part,engineering;
        private final StationTrace.Hull hull=new StationTrace.Hull(), galleryHull=new StationTrace.Hull();
        void trace(boolean gallery,BeltStationFrame next){
            if(Objects.equals(gallery?engineering:part,next))return;
            if(gallery)engineering=next;
            else part=next;
            markDirty();
        }
        private StationSignal.Reading reading = StationSignal.Reading.EMPTY;
        void remember(StationSignal dock, StationSignal gallery) {
            var next = reading.observe(dock, gallery);
            if (reading == next) return;
            reading = next;
            markDirty();
        }
        final OrbitalStationState station = new OrbitalStationState();
        UUID id() { return record.id(); }

        private Saved(AsteroidOrbitRecord record) {
            this.record = record;
            markDirty();
        }

        static Saved read(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
            var state = new Saved(AsteroidOrbitRecord.read(tag));
            if (tag.contains("LastX") && tag.contains("LastY") && tag.contains("LastZ")) {
                state.lastSeen = new Vec3d(tag.getDouble("LastX"), tag.getDouble("LastY"), tag.getDouble("LastZ"));
            }
            if(tag.contains("HullSlices"))state.hull.occupied=tag.getInt("HullSlices");
            if(tag.contains("GallerySlices"))state.galleryHull.occupied=tag.getInt("GallerySlices");
            state.ruinDesign=tag.getBoolean("RuinDesign");
            state.part=StationTrace.read(tag,"PhysicalFrame");
            state.engineering=StationTrace.read(tag,"GalleryFrame");
            state.reading = StationSignal.Reading.read(tag);
            state.station.read(tag);
            state.setDirty(false);
            return state;
        }

        void transition(AsteroidOrbitRecord.Phase phase) {
            record = record.withPhase(phase);
            markDirty();
        }

        @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
            if (lastSeen != null) {
                tag.putDouble("LastX", lastSeen.x);
                tag.putDouble("LastY", lastSeen.y);
                tag.putDouble("LastZ", lastSeen.z);
            }
            if(ruinDesign)tag.putBoolean("RuinDesign",true);
            if(part!=null)tag.putInt("HullSlices",hull.occupied);
            if(engineering!=null)tag.putInt("GallerySlices",galleryHull.occupied);
            StationTrace.write(tag,"PhysicalFrame",part);
            StationTrace.write(tag,"GalleryFrame",engineering);
            reading.write(tag);
            station.write(tag);
            return record.write(tag);
        }
    }
}
