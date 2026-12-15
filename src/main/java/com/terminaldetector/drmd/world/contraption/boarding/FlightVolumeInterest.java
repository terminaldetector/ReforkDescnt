package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.*;
import net.minecraft.util.math.*;
import java.util.*;
import java.util.function.Predicate;

/** Bounded asynchronous native interest ahead of the simulated suit or mounted hull.
 * The movement path still requires current FULL cubes independently of the lease. */
public final class FlightVolumeInterest {
    public static final int MAX_PILOTS=32,MAX_COLUMNS=16,MAX_CUBES=64,REQUESTS_PER_TICK=16;
    private static final double DEFAULT_LOAD_TICKS = 9;
    private static final int PROBE_INTERVAL = 4;
    private static final int PROBE_TIMEOUT = 30;
    private static final double MAX_PREDICTED_ACCELERATION = 64;
    private static final double MAX_LOOKAHEAD_DISTANCE = 96;
    private static final double SEGMENT_DISTANCE = 12;
    private static final ChunkTicketType<UUID> TICKET=ChunkTicketType.create("drmd_flight_volume",Comparator.<UUID>naturalOrder());
    private record Owner(UUID player,long column){}
    private record Probe(long column, D6ChunkPos cube, long since) {}
    private record Held(BodyVolumePlan.Column column, int priorityY) {}
    // During a loading stop the suit holds the same pose and model velocity for many ticks.
    // Reuse only an exact forecast; polling readiness and admitting pending requests continue.
    record Forecast(Box hull, Vec3d velocity, Vec3d acceleration, int bottom, int top, double loadTicks) {
        List<BodyVolumePlan.Column> plan() {
            return FlightVolumeInterest.plan(hull, velocity, acceleration, bottom, top, loadTicks);
        }
        /**
         * BCC already tracks the real player's immediate 3x3x3 neighbourhood, even
         * at minimum view distance. An extra viewer per column there changes the
         * priority of every pending cube and churns vanilla tickets at boundaries.
         * Keep a whole column if even one of its forecast cubes extends beyond it.
         */
        List<BodyVolumePlan.Column> supplemental(int px, int py, int pz) {
            // Bound the swept hull conservatively before allocating segment plans.
            // BodyVolumePlan pads each side by two blocks. The speed and braking
            // limits applied by plan() can only shorten this forecast.
            double t = MathHelper.clamp(.30 + loadTicks / DescentMod.TICKS_PER_SECOND, .50, 1.50);
            double pad = 2 + .5 * Math.min(MAX_PREDICTED_ACCELERATION, acceleration.length()) * t * t;
            if (covered(px, hull.minX, hull.maxX, velocity.x * t, pad)
                    && covered(py, hull.minY, hull.maxY, velocity.y * t, pad)
                    && covered(pz, hull.minZ, hull.maxZ, velocity.z * t, pad)) return List.of();
            var extra = new ArrayList<BodyVolumePlan.Column>();
            for (var column : plan()) {
                if (Math.abs(column.x() - px) > 1 || Math.abs(column.z() - pz) > 1
                        || column.minY() < py - 1 || column.maxY() > py + 1) extra.add(column);
            }
            return List.copyOf(extra);
        }
        private static boolean covered(int center, double min, double max, double travel, double pad) {
            return min + Math.min(0, travel) - pad >= (center - 1) * 16.0
                    && max + Math.max(0, travel) + pad < (center + 2) * 16.0;
        }
        int priorityY(BodyVolumePlan.Column column) {
            // BCC scores a cube by min(distance to range centre, distance to priorityY).
            // Keep the middle of the corridor hot but give the next boundary the same rank.
            if (velocity.y == 0) return column.centerY();
            int next = velocity.y > 0 ? (int)Math.ceil(hull.maxY / 16)
                                      : (int)Math.floor(hull.minY / 16) - 1;
            return Math.clamp(next, column.minY(), column.maxY());
        }
    }
    private static final class Lease {
        final UUID player;final Map<Long,Held> held=new HashMap<>();List<BodyVolumePlan.Column> wanted=List.of();
        Forecast forecast;
        int playerX, playerY, playerZ;
        UUID source;
        Vec3d velocity = Vec3d.ZERO;
        long velocityTick = Long.MIN_VALUE;
        Probe probe;
        long nextProbeTick = Long.MIN_VALUE;
        double loadTicks = DEFAULT_LOAD_TICKS;
        Lease(UUID player){this.player=player;}
    }
    private static final class State {final Map<UUID,Lease> leases=new LinkedHashMap<>();int cursor;long tick=Long.MIN_VALUE;}
    private static final Map<ServerWorld,State> WORLDS=new WeakHashMap<>();
    private FlightVolumeInterest(){}

    private static PyroShipEntity pilotedShip(ServerPlayerEntity player) {
        return player.getVehicle() instanceof PyroShipEntity ship
                && ship.getFirstPassenger() == player && !ship.isRemoved()
                && player.isAlive() && !player.isSpectator() && !player.isSleeping()
                && DescentPlayerData.get(player).isEnabled() ? ship : null;
    }

    /** Loaded metadata only. An unavailable envelope holds translation for this tick. */
    public static boolean permitsShipMove(ServerWorld world, Box hull, Vec3d step) {
        var backend = CubicAvailability.backend(world);
        if (backend == CubicAvailability.Backend.STOCK) return true;
        double distanceSquared = step.lengthSquared();
        if (backend != CubicAvailability.Backend.NATIVE_CUBIC || !Double.isFinite(distanceSquared)
                || distanceSquared > MAX_LOOKAHEAD_DISTANCE * MAX_LOOKAHEAD_DISTANCE) return false;
        var hullSweep = hull.stretch(step);
        int bottom = world.getBottomY();
        int top = world.getTopY();
        if (hullSweep.minY < bottom || hullSweep.maxY > top) return false;
        List<BodyVolumePlan.Column> swept;
        try {
            swept = columns(hullSweep, bottom, top);
        } catch (IllegalArgumentException invalidPosition) {
            return false;
        }
        if (swept.isEmpty() || swept.size() > MAX_COLUMNS) return false;
        int cubes = 0;
        for (var column : swept) {
            cubes += cubeCount(column);
            if (cubes > MAX_CUBES) return false;
            for (int y = column.minY(); y <= column.maxY(); y++) {
                if (!CubicAvailability.available(world, new D6ChunkPos(column.x(), y, column.z()))) return false;
            }
        }
        return true;
    }

    static void tick(ServerWorld world, List<ServerPlayerEntity> players, Predicate<ServerPlayerEntity> suitPilot){
        if(!world.getServer().isOnThread())throw new IllegalStateException("flight interest requires owner thread");
        if(CubicAvailability.backend(world)!=CubicAvailability.Backend.NATIVE_CUBIC){close(world);return;}
        var state=WORLDS.computeIfAbsent(world,ignored->new State());
        long now=world.getServer().getTicks();if(state.tick==now)return;state.tick=now;
        var present=new HashSet<UUID>();
        for(var player:players){
            if(present.size()>=MAX_PILOTS)break;
            if(player.getWorld()!=world||player.isRemoved())continue;
            var ship = pilotedShip(player);
            if (ship == null && !suitPilot.test(player)) continue;
            var id=player.getUuid();present.add(id);
            var lease=state.leases.computeIfAbsent(id,Lease::new);
            UUID source = ship == null ? id : ship.getUuid();
            if (!source.equals(lease.source)) {
                lease.source = source;
                lease.forecast = null;
                lease.velocityTick = Long.MIN_VALUE;
                lease.probe = null;
                lease.nextProbeTick = Long.MIN_VALUE;
                lease.loadTicks = DEFAULT_LOAD_TICKS;
            }
            pollReadiness(world, lease, now);
            Vec3d velocity = ship == null ? DescentPlayerData.get(player).getFlightVelocity()
                    : ship.getVelocity().multiply(DescentMod.TICKS_PER_SECOND);
            Vec3d acceleration = lease.velocityTick == now - 1
                    ? velocity.subtract(lease.velocity).multiply(DescentMod.TICKS_PER_SECOND) : Vec3d.ZERO;
            lease.velocity = velocity;
            lease.velocityTick = now;
            var forecast = new Forecast(ship == null ? player.getBoundingBox() : ship.getBoundingBox(),
                    velocity, acceleration, world.getBottomY(), world.getTopY(), lease.loadTicks);
            int px = player.getBlockX() >> 4, py = player.getBlockY() >> 4, pz = player.getBlockZ() >> 4;
            if (forecast.equals(lease.forecast) && lease.playerX == px && lease.playerY == py && lease.playerZ == pz) continue;
            lease.forecast = forecast;
            lease.playerX = px;
            lease.playerY = py;
            lease.playerZ = pz;
            lease.wanted = forecast.supplemental(px, py, pz);
            if (lease.held.isEmpty()) continue;
            var desired=new HashSet<Long>();for(var column:lease.wanted)desired.add(column.key());
            for(var held:List.copyOf(lease.held.values()))if(!desired.contains(held.column().key()))drop(world,lease,held.column());
        }
        for(var id:List.copyOf(state.leases.keySet()))if(!present.contains(id))release(world,id);
        var leases=new ArrayList<>(state.leases.values());int budget=REQUESTS_PER_TICK;
        int start=leases.isEmpty()?0:Math.floorMod(state.cursor++,leases.size());
        for(int i=0;i<leases.size()&&budget>0;i++){
            var lease=leases.get((start+i)%leases.size());
            if (lease.wanted.isEmpty()) continue;
            int cubes=lease.held.values().stream().mapToInt(h -> cubeCount(h.column())).sum();
            Probe frontier = null;
            boolean mayProbe = lease.probe == null && now >= lease.nextProbeTick;
            for(var column:lease.wanted){
                var held=lease.held.get(column.key());
                var previous=held==null?null:held.column();
                int priorityY=lease.forecast.priorityY(column);
                if(column.equals(previous)&&held.priorityY()==priorityY)continue;
                int previousCubes=previous==null?0:cubeCount(previous);
                int change=cubeCount(column)-previousCubes;
                if(cubes+change>MAX_CUBES)continue;
                if(budget==0)break;budget--;
                // BCC diffs updates by owner. Keep its overlapping cubes and the
                // column's vanilla ticket when the pilot moves the vertical range.
                if(hold(world,lease.player,column,priorityY,previous==null)){
                    lease.held.put(column.key(),new Held(column,priorityY));
                    cubes+=change;
                    if (mayProbe) {
                        Probe offered = frontier(column, previous, lease.velocity.y, now);
                        if (offered != null) frontier = offered;
                    }
                }else if(previous!=null){
                    drop(world,lease,previous);
                    cubes-=previousCubes;
                }
            }
            if (frontier != null) {
                lease.nextProbeTick = now + PROBE_INTERVAL;
                if (!CubicAvailability.available(world, frontier.cube())) lease.probe = frontier;
            }
        }
        if(state.leases.isEmpty())WORLDS.remove(world);
    }
    /** Initial forecast until a native FULL readiness sample is available. */
    public static List<BodyVolumePlan.Column> plan(Vec3d position,Vec3d velocity,double width,double height,int bottom,int top){
        return plan(position, velocity, Vec3d.ZERO, width, height, bottom, top, DEFAULT_LOAD_TICKS);
    }

    /**
     * Forecast only a bounded prefix of the path. The current padded hull is first, then
     * contiguous swept segments in travel order. FULL checks still decide actual movement.
     */
    public static List<BodyVolumePlan.Column> plan(Vec3d position, Vec3d velocity, Vec3d acceleration,
                                                 double width, double height, int bottom, int top,
                                                 double loadTicks) {
        if (!Double.isFinite(position.lengthSquared()) || !Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0 || height <= 0) return List.of();

        var near = new Box(position.x - width / 2, position.y, position.z - width / 2,
                position.x + width / 2, position.y + height, position.z + width / 2);
        return plan(near, velocity, acceleration, bottom, top, loadTicks);
    }

    public static List<BodyVolumePlan.Column> plan(Box near, Vec3d velocity, Vec3d acceleration,
                                                 int bottom, int top, double loadTicks) {
        if (!Double.isFinite(velocity.lengthSquared()) || !Double.isFinite(acceleration.lengthSquared())
                || !Double.isFinite(loadTicks) || bottom >= top) return List.of();
        var wanted = new LinkedHashMap<Long, BodyVolumePlan.Column>();
        int cubes;
        try {
            cubes = admit(wanted, columns(near, bottom, top), 0);
        } catch (IllegalArgumentException invalidPosition) {
            return List.of();
        }
        if (cubes <= 0) return List.of();

        double speed = velocity.length();
        double accelerationMagnitude = acceleration.length();
        if (accelerationMagnitude > MAX_PREDICTED_ACCELERATION) {
            acceleration = acceleration.multiply(MAX_PREDICTED_ACCELERATION / accelerationMagnitude);
            accelerationMagnitude = MAX_PREDICTED_ACCELERATION;
        }
        if (speed < 1e-6 && accelerationMagnitude < 1e-6) return List.copyOf(wanted.values());

        double horizon = MathHelper.clamp(.30 + loadTicks / DescentMod.TICKS_PER_SECOND, .50, 1.50);
        if (speed > 1e-6) {
            double longitudinal = velocity.dotProduct(acceleration) / speed;
            if (longitudinal < 0) horizon = Math.min(horizon, speed / -longitudinal);
        }
        double travelLimitSeconds = 2 * MAX_LOOKAHEAD_DISTANCE
                / (speed + Math.sqrt(speed * speed + 2 * accelerationMagnitude * MAX_LOOKAHEAD_DISTANCE));
        horizon = Math.min(horizon, travelLimitSeconds);
        // The largest segment is last when speed is increasing. Size steps by that upper bound.
        int segments = Math.max(1, (int) Math.ceil(horizon * (speed + accelerationMagnitude * horizon) / SEGMENT_DISTANCE));
        Vec3d previous = Vec3d.ZERO;
        for (int step = 1; step <= segments; step++) {
            double t = horizon * step / segments;
            Vec3d next = velocity.multiply(t).add(acceleration.multiply(.5 * t * t));
            int admitted;
            try {
                var span = near.offset(previous).stretch(next.subtract(previous));
                admitted = admit(wanted, columns(span, bottom, top), cubes);
            } catch (IllegalArgumentException outsideEnvelope) {
                break;
            }
            if (admitted < 0) break;
            cubes = admitted;
            previous = next;
        }
        return List.copyOf(wanted.values());
    }

    private static List<BodyVolumePlan.Column> columns(Box box, int bottom, int top) {
        return BodyVolumePlan.columns(new BodyBounds(new Vec3(box.minX, box.minY, box.minZ),
                new Vec3(box.maxX, box.maxY, box.maxZ)), bottom, top);
    }

    private static int admit(Map<Long, BodyVolumePlan.Column> wanted, List<BodyVolumePlan.Column> segment, int cubes) {
        int columns = wanted.size();
        for (var requested : segment) {
            var existing = wanted.get(requested.key());
            if (existing == null) {
                columns++;
                cubes += cubeCount(requested);
            } else {
                cubes += Math.max(existing.maxY(), requested.maxY()) - Math.min(existing.minY(), requested.minY())
                        + 1 - cubeCount(existing);
            }
            if (columns > MAX_COLUMNS || cubes > MAX_CUBES) return -1;
        }
        for (var requested : segment) {
            var existing = wanted.get(requested.key());
            if (existing == null) {
                wanted.put(requested.key(), requested);
            } else if (requested.minY() < existing.minY() || requested.maxY() > existing.maxY()) {
                wanted.put(requested.key(), new BodyVolumePlan.Column(existing.x(), existing.z(),
                        Math.min(existing.minY(), requested.minY()), Math.max(existing.maxY(), requested.maxY())));
            }
        }
        return cubes;
    }

    private static void pollReadiness(ServerWorld world, Lease lease, long now) {
        Probe probe = lease.probe;
        if (probe == null || now < lease.nextProbeTick) return;
        lease.nextProbeTick = now + PROBE_INTERVAL;
        var held = lease.held.get(probe.column());
        int y = probe.cube().y();
        if (held == null || y < held.column().minY() || y > held.column().maxY()) {
            lease.probe = null;
            return;
        }
        long elapsed = now - probe.since();
        if (!CubicAvailability.available(world, probe.cube()) && elapsed < PROBE_TIMEOUT) return;
        lease.loadTicks += (Math.min(PROBE_TIMEOUT, elapsed) - lease.loadTicks) * .25;
        lease.probe = null;
    }

    private static Probe frontier(BodyVolumePlan.Column column, BodyVolumePlan.Column previous, double vertical, long now) {
        int y;
        if (previous == null) y = vertical < 0 ? column.minY() : column.maxY();
        else if (vertical < 0 && column.minY() < previous.minY()) y = column.minY();
        else if (column.maxY() > previous.maxY()) y = column.maxY();
        else if (column.minY() < previous.minY()) y = column.minY();
        else return null;
        return new Probe(column.key(), new D6ChunkPos(column.x(), y, column.z()), now);
    }
    private static int cubeCount(BodyVolumePlan.Column column){return column.maxY()-column.minY()+1;}
    private static boolean hold(ServerWorld world,UUID player,BodyVolumePlan.Column c,int priorityY,boolean addTicket){
        var min=new BlockPos(c.x()*16,c.minY()*16,c.z()*16);var max=new BlockPos(c.x()*16+15,c.maxY()*16+15,c.z()*16+15);
        if(!world.getWorldBorder().contains(min)||!world.getWorldBorder().contains(max)||!min.equals(BlockPos.fromLong(min.asLong()))||!max.equals(BlockPos.fromLong(max.asLong())))return false;
        if(!BodyVolumeLeases.requestNativeInterest(world,new Owner(player,c.key()),c,priorityY))return false;
        if(addTicket)world.getChunkManager().addTicket(TICKET,new ChunkPos(c.x(),c.z()),2,player);
        return true;
    }
    private static void drop(ServerWorld world,Lease lease,BodyVolumePlan.Column c){
        world.getChunkManager().removeTicket(TICKET,new ChunkPos(c.x(),c.z()),2,lease.player);
        BodyVolumeLeases.releaseNativeInterest(world,new Owner(lease.player,c.key()));lease.held.remove(c.key());
    }
    static void release(ServerWorld world,UUID player){
        var state=WORLDS.get(world);if(state==null)return;var lease=state.leases.remove(player);if(lease==null)return;
        for(var c:List.copyOf(lease.held.values()))drop(world,lease,c.column());
    }
    static void close(ServerWorld world){
        var state=WORLDS.get(world);if(state==null)return;
        for(var id:List.copyOf(state.leases.keySet()))release(world,id);WORLDS.remove(world);
    }
}
