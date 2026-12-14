package com.terminaldetector.drmd.flightcheck;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import net.minecraft.client.MinecraftClient;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Isolated client fixture. Arm with -Ddrmd.test.flightTicks=true, start by enabling H in single player.
 * Only change held keys. The actual pilot, collision and network code own the entire trajectory. */
@Mod("drmd_flightcheck")
public final class FlightCheck {
    private static final int LENGTH = 360;
    private final long[] frames = new long[8192], server = new long[2048], client = new long[LENGTH];
    private final double[] positions = new double[LENGTH * 3];
    private final int[] inputs = new int[LENGTH];
    private int tick, frameCount, serverCount;
    private volatile boolean recording;
    private boolean done;
    private long clientStart, serverStart, lastFrame;

    public FlightCheck() {
        if (FMLEnvironment.dist != Dist.CLIENT || !Boolean.getBoolean("drmd.test.flightTicks")) return;
        var events = MinecraftForge.EVENT_BUS;
        events.addListener((TickEvent.ClientTickEvent.Pre e) -> start());
        events.addListener((TickEvent.ClientTickEvent.Post e) -> end());
        events.addListener((TickEvent.RenderTickEvent.Post e) -> frame());
        events.addListener((TickEvent.ServerTickEvent.Pre e) -> serverStart = recording ? System.nanoTime() : 0);
        events.addListener((TickEvent.ServerTickEvent.Post e) -> serverEnd());
    }

    private synchronized void serverEnd() {
        if (serverStart != 0 && recording && serverCount < server.length)
            server[serverCount++] = System.nanoTime() - serverStart;
    }

    private void frame() {
        if (!recording) return;
        long now = System.nanoTime();
        if (lastFrame != 0 && frameCount < frames.length) frames[frameCount++] = now - lastFrame;
        lastFrame = now;
    }

    private static void keys(MinecraftClient mc, int phase) {
        mc.options.forwardKey.setPressed(phase == 0);
        mc.options.backKey.setPressed(phase == 2);
        mc.options.rightKey.setPressed(phase == 4);
        mc.options.leftKey.setPressed(phase == 6);
    }

    private void start() {
        if (done) return;
        var mc = MinecraftClient.getInstance();
        if (!DescentClientState.enabled || mc.player == null || mc.getServer() == null
                || mc.currentScreen != null || mc.player.isSpectator() || mc.player.hasVehicle()) {
            if (recording) {
                keys(mc,-1);
                recording = false;
                done = true;
                System.out.println("FLIGHT_CHECK_ABORT tick=" + tick);
            }
            return;
        }
        if (!recording) {
            System.out.println("FLIGHT_CHECK_BEGIN");
            recording = true;
        }
        // 20 ticks idle, two passes of four 28-tick burns each followed by 12 ticks of coast.
        int t = tick - 20;
        keys(mc,t >= 0 && t < 320 && t % 40 < 28 ? (t / 40 % 4) * 2 : -1);
        clientStart = System.nanoTime();
    }

    private void end() {
        if (!recording) return;
        var mc = MinecraftClient.getInstance();
        client[tick] = System.nanoTime() - clientStart;
        if (mc.player == null || !DescentClientState.enabled) {
            recording = false;
            done = true;
            keys(mc,-1);
            System.out.println("FLIGHT_CHECK_ABORT tick=" + tick);
            return;
        }
        var p = mc.player.getPos();
        positions[3*tick] = p.x;
        positions[3*tick+1] = p.y;
        positions[3*tick+2] = p.z;
        inputs[tick] = (int)(DescentKeybinds.inputForward() + 2 * DescentKeybinds.inputStrafe());
        if (++tick < LENGTH) return;
        recording = false;
        done = true;
        keys(mc,-1);
        write();
    }

    private synchronized void write() {
        var data = new StringBuilder("event,index,duration_ns,x,y,z,input\n");
        for (int i=0;i<tick;i++) data.append("client,").append(i).append(',').append(client[i])
                .append(',').append(positions[3*i]).append(',').append(positions[3*i+1])
                .append(',').append(positions[3*i+2]).append(',').append(inputs[i]).append('\n');
        for (int i=0;i<serverCount;i++) data.append("server,").append(i).append(',').append(server[i]).append(",,,,\n");
        for (int i=0;i<frameCount;i++) data.append("frame,").append(i).append(',').append(frames[i]).append(",,,,\n");
        try {
            var path = Files.createTempFile(Path.of("."),"flight-check-", ".csv");
            Files.writeString(path,data);
            System.out.println("FLIGHT_CHECK_END " + path.getFileName());
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot write timing capture",ex);
        }
    }
}
