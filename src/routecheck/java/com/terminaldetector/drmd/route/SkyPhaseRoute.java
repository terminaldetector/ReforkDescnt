package com.terminaldetector.drmd.route;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.DescentClient;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Staged visual checks in a disposable ProbeMoon copy. This is not a travel test. */
final class SkyPhaseRoute {
    private record Shot(String name, int y, int phase, int hour, float yaw, float pitch) {
        long time() { return phase * 24000L + hour; }
    }
    private static final Path OUTPUT = Path.of("sky-phase-frames");
    private static final List<Shot> SHOTS = List.of(
            new Shot("hybrid-slope", 72, 0, 6000, -90, 34),
            new Shot("ground-day-0", 72, 0, 8500, -90, -84),
            new Shot("ground-day-1", 72, 1, 8500, -90, -84),
            new Shot("ground-day-2", 72, 2, 8500, -90, -84),
            new Shot("ground-day-3", 72, 3, 8500, -90, -84),
            new Shot("ground-day-4", 72, 4, 8500, -90, -84),
            new Shot("ground-day-5", 72, 5, 8500, -90, -84),
            new Shot("ground-day-6", 72, 6, 8500, -90, -84),
            new Shot("ground-day-7", 72, 7, 8500, -90, -84),
            new Shot("ground-noon", 72, 2, 6000, -90, -84),
            new Shot("ground-night", 72, 0, 18000, -90, -78),
            new Shot("orbit-day-0", 5100, 0, 8500, -90, -84),
            new Shot("orbit-day-1", 5100, 1, 8500, -90, -84),
            new Shot("orbit-day-2", 5100, 2, 8500, -90, -84),
            new Shot("orbit-day-3", 5100, 3, 8500, -90, -84),
            new Shot("orbit-day-4", 5100, 4, 8500, -90, -84),
            new Shot("orbit-day-5", 5100, 5, 8500, -90, -84),
            new Shot("orbit-day-6", 5100, 6, 8500, -90, -84),
            new Shot("orbit-day-7", 5100, 7, 8500, -90, -84),
            new Shot("orbit-noon", 5100, 2, 6000, -90, -84),
            new Shot("orbit-night", 5100, 0, 18000, -90, -78),
            new Shot("orbit-night-down", 5100, 0, 18000, 90, 85),
            new Shot("orbit-day-down", 5100, 0, 6000, 90, 85),
            new Shot("orbit-horizon", 5100, 0, 6000, -90, 0));

    private final List<String> log = new ArrayList<>();
    private volatile int applied = -1;
    private volatile String error;
    private World origin;
    private int index, frames;
    private long start, requested, stableSince;
    private float yaw, pitch;
    private boolean done;
    private BlockPos slope;
    private static final boolean CHECK_DELTAS = Boolean.getBoolean("drmd.test.deltaSync");
    private static final BlockPos FIRST = new BlockPos(11, 74, 8), SECOND = FIRST.east();
    private int deltaStep;
    private volatile int deltaApplied;

    void register() {
        ClientTickEvents.START_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(this::render);
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        if (origin == null) {
            if (client.player == null || client.world == null || client.currentScreen != null
                    || !client.isIntegratedServerRunning() || client.getServer() == null) return;
            origin = client.world;
            start = System.nanoTime();
            DescentClient.markUserFlightChoice();
            client.options.pauseOnLostFocus = false;
            client.options.setPerspective(Perspective.FIRST_PERSON);
            client.options.getFov().setValue(83);
            client.inGameHud.getChatHud().clear(false);
            client.getToastManager().clear();
            DescentConfig.hud = DescentConfig.cockpit = DescentConfig.weaponView = false;
            record("SKY_PHASE_START|staged|no forced cubes|" + (CHECK_DELTAS ? "temporary block markers" : "no block edits"));
        }
        if (client.world != origin || client.player == null || client.getServer() == null) {
            finish(client, "disconnected");
            return;
        }
        if (error != null || System.nanoTime() - start >= 165_000_000_000L) {
            finish(client, error == null ? "deadline-" + SHOTS.get(index).name : error);
            return;
        }
        client.options.hudHidden = true;
        DescentClientState.enabled = false;
        if (requested == 0) request(client, index);
        client.player.setYaw(yaw);
        client.player.setPitch(pitch);
    }

    private void request(MinecraftClient client, int step) {
        Shot shot = SHOTS.get(step);
        requested = System.nanoTime();
        stableSince = 0;
        frames = 0;
        yaw = shot.yaw;
        pitch = shot.pitch;
        client.options.getFov().setValue(shot.y > 5000 ? 109 : step == 0 ? 83 : 48);
        var server = client.getServer();
        var pilot = client.player.getUuid();
        server.execute(() -> {
            var player = server.getPlayerManager().getPlayer(pilot);
            var world = server.getOverworld();
            if (player == null || player.getServerWorld() != world || !ContinuumAltitudeProfile.hasCubicMoon(world)
                    || !server.getSavePath(WorldSavePath.ROOT).normalize().endsWith("ProbeMoon")) {
                error = "expected-disposable-ProbeMoon";
                return;
            }
            if (step == 0) {
                FlightSystem.forceDisable(player, DescentPlayerData.get(player));
                player.changeGameMode(GameMode.SPECTATOR);
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                world.setWeather(6000, 0, false, false);
            }
            if (CHECK_DELTAS && shot.name.equals("orbit-night")) {
                // After the climb, ask vanilla to broadcast a section update in
                // the same column at the old Y. No edits or tickets are needed.
                world.getChunkManager().markForUpdate(FIRST);
                world.getChunkManager().markForUpdate(SECOND);
                System.out.println("SKY_PHASE_REBROADCAST|ground section 0,4,0");
            }
            world.setTimeOfDay(shot.time());
            player.networkHandler.sendPacket(new WorldTimeUpdateS2CPacket(world.getTime(), shot.time(), false));
            if (step == 0 || shot.y != SHOTS.get(step - 1).y) {
                player.setVelocity(Vec3d.ZERO);
                player.teleport(world, 8.5, shot.y, 8.5, Set.of(), shot.yaw, shot.pitch);
            }
            System.out.println("SKY_PHASE_SERVER|" + shot.name + "|pos=" + player.getPos()
                    + "|time=" + world.getTimeOfDay() + "|phase=" + world.getMoonPhase());
            applied = step;
        });
    }

    // Only sample the already loaded 16x16x16 spawn section. Prefer a real elevation
    // change in natural material, without generating a test staircase in the save.
    private static BlockPos locateSlope(MinecraftClient client) {
        var chunk = CubicAvailability.loadedColumn(client.world, 0, 0);
        if (chunk == null) return null;
        BlockPos best = null;
        double bestScore = -1;
        for (int z = 1; z < 15; z++) for (int x = 1; x < 15; x++) {
            double range = Math.hypot(x - 8, z - 8);
            if (range < 3) continue;
            for (int y = 77; y >= 64; --y) {
                var pos = new BlockPos(x, y, z);
                var current = chunk.getBlockState(pos);
                if (current.isAir() || current.isReplaceable()) continue;
                if (!NaturalGeometry.applies(current)) break;
                int open = 0;
                for (var adjacent : List.of(pos.north(), pos.south(), pos.east(), pos.west())) {
                    if (chunk.getBlockState(adjacent).isAir()) ++open;
                }
                double score = open * 10 + 8 - Math.abs(range - 5);
                if (open > 0 && score > bestScore) {
                    best = pos;
                    bestScore = score;
                }
                break;
            }
        }
        return best;
    }

    // Run only after request() has verified the disposable save and the client
    // is receiving its spawn cube. Require the remote change before the next edit.
    private boolean checkDeltas(MinecraftClient client) {
        if (deltaStep == 4) return true;
        if (deltaApplied != deltaStep) return false;
        var a = client.world.getBlockState(FIRST);
        var b = client.world.getBlockState(SECOND);
        if (deltaStep == 1 && !(a.isOf(Blocks.GOLD_BLOCK) && b.isOf(Blocks.DIAMOND_BLOCK))) return false;
        if (deltaStep == 2 && !(a.isOf(Blocks.EMERALD_BLOCK) && b.isOf(Blocks.DIAMOND_BLOCK))) return false;
        if (deltaStep == 3 && !(a.isOf(Blocks.AIR) && b.isOf(Blocks.AIR))) return false;
        if (deltaStep > 0) record("SKY_PHASE_DELTA|" + deltaStep + "|" + a + "|" + b);
        int step = ++deltaStep;
        if (step == 4) return true;
        var server = client.getServer();
        server.execute(() -> {
            var world = server.getOverworld();
            if (!server.getSavePath(WorldSavePath.ROOT).normalize().endsWith("ProbeMoon")
                    || !CubicAvailability.available(world, com.terminaldetector.drmd.d6.D6ChunkPos.ofBlock(
                            FIRST.getX(), FIRST.getY(), FIRST.getZ()))
                    || step == 1 && (!world.getBlockState(FIRST).isOf(Blocks.AIR)
                            || !world.getBlockState(SECOND).isOf(Blocks.AIR))) {
                error = "delta-fixture-unavailable";
                return;
            }
            var next = step == 1 ? Blocks.GOLD_BLOCK : step == 2 ? Blocks.EMERALD_BLOCK : Blocks.AIR;
            world.setBlockState(FIRST, next.getDefaultState(), Block.NOTIFY_LISTENERS);
            if (step != 2) world.setBlockState(SECOND, (step == 1 ? Blocks.DIAMOND_BLOCK : Blocks.AIR).getDefaultState(),
                    Block.NOTIFY_LISTENERS);
            deltaApplied = step;
        });
        return false;
    }

    private void render(WorldRenderContext context) {
        if (OffscreenWorldView.busy()) return;
        var earth = EarthDrawWitness.finishFrame();
        int moonCalls = EarthDrawWitness.finishMoon();
        if (done || origin == null || applied != index || requested == 0) return;
        var client = MinecraftClient.getInstance();
        var eye = context.camera().getPos();
        Shot shot = SHOTS.get(index);
        long now = System.nanoTime();
        boolean ready = client.world == origin && client.player != null && client.currentScreen == null
                && client.options.hudHidden && client.options.getPerspective() == Perspective.FIRST_PERSON
                && client.player.isSpectator() && client.player.getPos().squaredDistanceTo(8.5, shot.y, 8.5) < .01
                && eye.squaredDistanceTo(8.5, shot.y + 1.62, 8.5) < .1
                && client.world.getTimeOfDay() == shot.time() && client.world.getMoonPhase() == shot.phase
                && AltitudeSkyRoute.resident(client.world, eye);
        if (ready && CHECK_DELTAS && shot.name.equals("ground-night") && !checkDeltas(client)) return;
        if (ready && index == 0) {
            if (slope == null) {
                slope = locateSlope(client);
                if (slope == null) {
                    record("SKY_PHASE_WARNING|no exposed natural ledge in spawn section");
                    slope = new BlockPos(13, 68, 8);
                }
                var target = Vec3d.ofCenter(slope).subtract(eye);
                yaw = (float)Math.toDegrees(Math.atan2(-target.x, target.z));
                pitch = (float)-Math.toDegrees(Math.atan2(target.y, target.horizontalLength()));
                record("SKY_PHASE_SLOPE|" + slope + "|block=" + client.world.getBlockState(slope));
            }
            ready = client.worldRenderer.isRenderingReady(slope);
        }
        if (!ready || Math.abs(MathHelper.wrapDegrees(context.camera().getYaw() - yaw)) > .5
                || Math.abs(context.camera().getPitch() - pitch) > .5) {
            stableSince = 0;
            frames = 0;
            return;
        }
        if (moonCalls != 1) { stableSince = 0; frames = 0; return; }
        if (stableSince == 0) stableSince = now;
        if (++frames < 4 || now - stableSince < (index == 0 ? 2_000_000_000L : 650_000_000L)) return;
        try (var image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            Files.createDirectories(OUTPUT);
            image.writeTo(OUTPUT.resolve(shot.name + ".png"));
        } catch (IOException failure) {
            finish(client, "capture-" + failure);
            return;
        }
        record(String.format(Locale.ROOT, "SKY_PHASE_FRAME|%s|eye=%.2f,%.2f,%.2f|yaw=%.2f|pitch=%.2f"
                + "|phase=%d|time=%d|cube=true|moonCalls=%d|earthIndices=%d|waitMs=%d",
                shot.name, eye.x, eye.y, eye.z, yaw, pitch, client.world.getMoonPhase(),
                client.world.getTimeOfDay(), moonCalls, earth.indices(), (now - requested) / 1_000_000));
        requested = 0;
        if (++index == SHOTS.size()) finish(client, "captured");
    }

    private void record(String message) {
        log.add(message);
        System.out.println(message);
    }

    private void finish(MinecraftClient client, String status) {
        done = true;
        record("SKY_PHASE_DONE|" + status + "|frames=" + index + "|elapsedMs=" + (System.nanoTime() - start) / 1_000_000);
        try {
            Files.createDirectories(OUTPUT);
            Files.write(OUTPUT.resolve("result.txt"), log);
        } catch (IOException failure) {
            failure.printStackTrace();
        }
        client.scheduleStop();
    }
}
