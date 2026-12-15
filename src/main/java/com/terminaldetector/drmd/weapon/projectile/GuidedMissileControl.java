package com.terminaldetector.drmd.weapon.projectile;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerLifecycleEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayConnectionEvents;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** A temporary, owner-only piloting link to the ordinary authoritative projectile. */
public final class GuidedMissileControl {
    public static final int SNAPSHOT_INTERVAL = 2;
    public static final int LINK_TIMEOUT = 20;
    private static final int MAX_LINK_DISTANCE = 256;
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    public enum Phase { OPEN, FLYING, RELEASED, FINISHED, LOST }

    public record Input(UUID token, int sequence, boolean release, float yaw, float pitch) implements CustomPayload {
        public static final Id<Input> ID = new Id<>(Identifier.of("drmd", "guided_input"));
        public static final PacketCodec<RegistryByteBuf, Input> CODEC = PacketCodec.of(
                (p, b) -> {
                    b.writeUuid(p.token);
                    b.writeVarInt(p.sequence);
                    b.writeBoolean(p.release);
                    b.writeFloat(p.yaw);
                    b.writeFloat(p.pitch);
                },
                b -> new Input(b.readUuid(), b.readVarInt(), b.readBoolean(), b.readFloat(), b.readFloat()));

        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record State(UUID token, Identifier dimension, Phase phase, int entityId, int lifeTicks,
                        Vec3d position, Quat attitude) implements CustomPayload {
        public static final Id<State> ID = new Id<>(Identifier.of("drmd", "guided_state"));
        public static final PacketCodec<RegistryByteBuf, State> CODEC = PacketCodec.of(
                (p, b) -> {
                    b.writeUuid(p.token);
                    b.writeIdentifier(p.dimension);
                    b.writeEnumConstant(p.phase);
                    if (!p.isOpen()) return;
                    b.writeVarInt(p.entityId);
                    b.writeVarInt(p.lifeTicks);
                    b.writeDouble(p.position.x);
                    b.writeDouble(p.position.y);
                    b.writeDouble(p.position.z);
                    b.writeFloat((float) p.attitude.x());
                    b.writeFloat((float) p.attitude.y());
                    b.writeFloat((float) p.attitude.z());
                    b.writeFloat((float) p.attitude.w());
                },
                b -> {
                    UUID token = b.readUuid();
                    Identifier dimension = b.readIdentifier();
                    Phase phase = b.readEnumConstant(Phase.class);
                    if (phase != Phase.OPEN && phase != Phase.FLYING) {
                        return new State(token, dimension, phase, 0, 0, Vec3d.ZERO, Quat.IDENTITY);
                    }
                    return new State(token, dimension, phase, b.readVarInt(), b.readVarInt(),
                            new Vec3d(b.readDouble(), b.readDouble(), b.readDouble()),
                            new Quat(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat()).normalized());
                });

        public boolean isOpen() {
            return phase == Phase.OPEN || phase == Phase.FLYING;
        }

        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    private GuidedMissileControl() {}

    public static void register() {
        PayloadTypeRegistry.playC2S().register(Input.ID, Input.CODEC);
        PayloadTypeRegistry.playS2C().register(State.ID, State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Input.ID, (p, c) -> receive(c.player(), p));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Session session = SESSIONS.get(handler.player.getUuid());
            if (session != null && session.pilot == handler.player) SESSIONS.remove(handler.player.getUuid());
        });
        ServerTickEvents.END_SERVER_TICK.register(GuidedMissileControl::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server ->
                SESSIONS.values().removeIf(session -> session.world.getServer() == server));
    }

    public static void launch(PlayerEntity owner, ProjectileEntity projectile) {
        if (!(owner instanceof ServerPlayerEntity pilot) || projectile == null
                || !projectile.isAlive() || !pilot.isAlive() || pilot.isSpectator()
                || pilot.getWorld() != projectile.getWorld() || !pilot.getUuid().equals(projectile.getOwnerUuid())
                || !ServerPlayNetworking.canSend(pilot, State.ID)) return;

        var session = new Session(pilot, projectile);
        var previous = SESSIONS.put(pilot.getUuid(), session);
        if (previous != null) previous.send(Phase.RELEASED);
        session.send(Phase.OPEN);
    }

    /** A new press on a linked bank disengages it, even during the item's cooldown. */
    public static boolean release(ServerPlayerEntity pilot) {
        Session session = SESSIONS.get(pilot.getUuid());
        if (session == null || session.pilot != pilot) return false;
        Phase closed = session.closed();
        SESSIONS.remove(pilot.getUuid());
        session.send(closed == null ? Phase.RELEASED : closed);
        return closed == null;
    }

    private static void receive(ServerPlayerEntity pilot, Input input) {
        Session session = SESSIONS.get(pilot.getUuid());
        if (session == null || session.pilot != pilot || pilot.isSpectator() || !pilot.isAlive()
                || pilot.getWorld() != session.world || !session.projectile.isAlive()) return;
        if (!session.commands.accept(input, session.world.getTime())) return;
        if (input.release) release(pilot);
    }

    public static Vec3d steer(ProjectileEntity projectile, Vec3d velocity, float degreesPerSecond) {
        Session session = SESSIONS.get(projectile.getOwnerUuid());
        if (session == null || session.projectile != projectile) return velocity;
        if (!session.pilotPresent() || session.timedOut() || !session.inRange() || session.interrupted()) return velocity;
        var pilot = session.pilot;
        var data = DescentPlayerData.get(pilot);
        return session.commands.apply(session.attitude, velocity, data.shipForward(pilot), data.shipUp(pilot), degreesPerSecond);
    }

    /** Share the pilot's 6DoF view, including roll, without taking the mouse from the ship.
     * Transport the pilot's up vector along the remaining arc to avoid a roll flip at the poles. */
    private static void follow(ShipAttitude view, Vec3d desired, Vec3d up, float degreesPerSecond) {
        if (!(degreesPerSecond > 0) || !Float.isFinite(degreesPerSecond) || !(desired.lengthSquared() > 1e-8)) return;
        Vec3d start = view.forward(), end = desired.normalize();
        Vec3d axis = start.crossProduct(end);
        double angle = Math.toDegrees(Math.atan2(axis.length(), start.dotProduct(end)));
        double step = degreesPerSecond / 20.0;
        if (angle <= step) {
            view.setForwardUp(end, up);
            return;
        }
        if (axis.lengthSquared() < 1e-8) axis = view.up();
        view.setForwardUp(ShipAttitude.rotate(start, axis, step), ShipAttitude.rotate(up, axis, step - angle));
    }

    /** A single axis-angle turn, with diagonal input sharing the same angular budget. */
    static void turn(ShipAttitude attitude, float yaw, float pitch, float degreesPerSecond) {
        double magnitude = Math.hypot(yaw, pitch);
        if (magnitude <= 1e-6 || !Double.isFinite(magnitude) || degreesPerSecond <= 0
                || !Float.isFinite(degreesPerSecond)) return;
        Vec3d axis = attitude.up().multiply(yaw).add(attitude.right().multiply(pitch)).normalize();
        double degrees = degreesPerSecond / 20.0 * Math.min(1.0, magnitude);
        attitude.setForwardUp(ShipAttitude.rotate(attitude.forward(), axis, degrees),
                ShipAttitude.rotate(attitude.up(), axis, degrees));
    }

    private static void tick(MinecraftServer server) {
        for (Iterator<Session> sessions = SESSIONS.values().iterator(); sessions.hasNext();) {
            Session session = sessions.next();
            if (session.world.getServer() != server) continue;
            Phase closed = session.closed();
            if (closed != null) {
                sessions.remove();
                session.send(closed);
            } else if (session.world.getTime() % SNAPSHOT_INTERVAL == 0) {
                session.send(Phase.FLYING);
            }
        }
    }

    /** Sequence and per-tick admission are independent of rendering and entity motion. */
    static final class Commands {
        private final UUID token;
        private int sequence = -1;
        private long lastReceived;
        private long lastTurn = Long.MIN_VALUE;
        private Input pending;
        private boolean manual;

        Commands(UUID token, long launchedAt) {
            this.token = token;
            lastReceived = launchedAt;
        }

        boolean expired(long tick) {
            return tick < lastReceived || tick - lastReceived > LINK_TIMEOUT;
        }

        boolean accept(Input command, long tick) {
            // Packet handling can run before END_SERVER_TICK retires a timed-out link.
            if (expired(tick) || !token.equals(command.token) || command.sequence <= sequence) return false;
            if (!command.release && (tick == lastTurn || !validAxis(command.yaw) || !validAxis(command.pitch))) {
                return false;
            }
            sequence = command.sequence;
            lastReceived = tick;
            pending = command.release ? null : command;
            if (!command.release) {
                lastTurn = tick;
                // A heartbeat carries zeroes. Only a real, accepted camera turn transfers control.
                if (command.yaw != 0 || command.pitch != 0) manual = true;
            }
            return true;
        }

        Input take() {
            Input command = pending;
            pending = null;
            return command;
        }

        Vec3d apply(ShipAttitude view, Vec3d velocity, Vec3d forward, Vec3d up, float rate) {
            Input command = take();
            if (!(velocity.lengthSquared() >= 1e-8)) return velocity;
            view.setForwardUp(velocity, view.up());
            if (!manual) follow(view, forward, up, rate);
            else if (command != null && (command.yaw != 0 || command.pitch != 0))
                turn(view, command.yaw, command.pitch, rate);
            else return velocity;
            return view.forward().multiply(velocity.length());
        }

        private static boolean validAxis(float value) {
            return Float.isFinite(value) && value >= -1 && value <= 1;
        }
    }

    /** Compare successive readings so a hit after regeneration also interrupts the link. */
    static final class Vitals {
        private float health, shield;
        private boolean interrupted;

        Vitals(float health, float shield) {
            this.health = health;
            this.shield = shield;
        }

        boolean update(float health, float shield) {
            interrupted |= health < this.health || shield < this.shield;
            this.health = health;
            this.shield = shield;
            return interrupted;
        }
    }

    private static final class Session {
        private final UUID token = UUID.randomUUID();
        private final ServerPlayerEntity pilot;
        private final ServerWorld world;
        private final ProjectileEntity projectile;
        private final ShipAttitude attitude = new ShipAttitude();
        private final Commands commands;
        private final Vitals vitals;

        Session(ServerPlayerEntity pilot, ProjectileEntity projectile) {
            this.pilot = pilot;
            this.world = pilot.getServerWorld();
            this.projectile = projectile;
            commands = new Commands(token, world.getTime());
            vitals = new Vitals(pilot.getHealth(), DescentPlayerData.get(pilot).getShield());
            Vec3d forward = projectile.getVelocity();
            if (forward.lengthSquared() < 1e-8) forward = DescentPlayerData.get(pilot).shipForward(pilot);
            attitude.setForwardUp(forward, DescentPlayerData.get(pilot).shipUp(pilot));
        }

        boolean pilotPresent() {
            return pilot.getWorld() == world && pilot.isAlive() && !pilot.isSpectator()
                    && world.getServer().getPlayerManager().getPlayer(pilot.getUuid()) == pilot;
        }

        boolean timedOut() {
            return commands.expired(world.getTime());
        }

        boolean interrupted() {
            return vitals.update(pilot.getHealth(), DescentPlayerData.get(pilot).getShield());
        }

        boolean inRange() {
            int viewDistance = Math.min(pilot.getViewDistance(), world.getServer().getPlayerManager().getViewDistance());
            int range = Math.min(MAX_LINK_DISTANCE, Math.max(1, viewDistance - 1) * 16);
            return projectile.squaredDistanceTo(pilot) <= range * range;
        }

        Phase closed() {
            if (!pilotPresent() || timedOut() || !inRange()) return Phase.LOST;
            if (!projectile.isAlive()) return Phase.FINISHED;
            if (interrupted()) return Phase.RELEASED;
            var access = WorldAccess.of(world);
            if (projectile.getWorld() != world
                    || !access.isVolumeAvailable(access.cubeAt(BlockPos.ofFloored(projectile.getPos())))) return Phase.LOST;
            return null;
        }

        void send(Phase phase) {
            if (world.getServer().getPlayerManager().getPlayer(pilot.getUuid()) != pilot
                    || !ServerPlayNetworking.canSend(pilot, State.ID)) return;
            ServerPlayNetworking.send(pilot, new State(token, world.getRegistryKey().getValue(), phase,
                    projectile.getId(), projectile.remainingLifeTicks(), projectile.getPos(), attitude.orientation()));
        }
    }
}
