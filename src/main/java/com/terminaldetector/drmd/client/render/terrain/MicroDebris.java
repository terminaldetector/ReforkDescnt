package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.CarvedDebris;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.particle.BlockDustParticle;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.Vec3d;
import java.util.SplittableRandom;

/** Short-lived visual chips share Minecraft's terrain particle batch and local collision queries. */
public final class MicroDebris {
    private static final ChipBudget BUDGET = new ChipBudget();
    private static final Chip[] LIVE = new Chip[ChipBudget.CAPACITY];
    private static int size;

    private MicroDebris() {}

    public static void register() {
        CarvedDebris.bindClient(MicroDebris::emit);
        ClientTickEvents.START_CLIENT_TICK.register(MicroDebris::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(MicroDebris::clear));
    }

    private static int limit(MinecraftClient client) {
        return switch (client.options.getParticles().getValue()) {
            case MINIMAL -> 0;
            case DECREASED -> DescentConfig.microDebrisBudget / 2;
            case ALL -> DescentConfig.microDebrisBudget;
        };
    }

    private static void clear() {
        while (size > 0) remove(size - 1);
        BUDGET.beginTick();
    }

    private static void remove(int index) {
        LIVE[index].markDead();
        LIVE[index] = LIVE[--size];
        LIVE[size] = null;
    }

    private static void tick(MinecraftClient client) {
        BUDGET.beginTick();
        if (size == 0 || client.isPaused()) return;
        int limit = limit(client);
        for (int i = size - 1; i >= 0; --i) {
            if (!LIVE[i].keep(client.world) || i >= limit) remove(i);
        }
    }

    private static void emit(CarvedBlockEntity cell, long removed) {
        var client = MinecraftClient.getInstance();
        if (!client.isOnThread() || client.world == null || cell.getWorld() != client.world
                || client.player == null || client.isPaused() || size >= limit(client)) return;
        var source = cell.source();
        if (!CarvedBlock.rigidMaterial(source) && !source.isIn(BlockTags.BASE_STONE_OVERWORLD)
                && !source.isIn(BlockTags.BASE_STONE_NETHER)) return;
        var camera = client.gameRenderer.getCamera();
        if (!camera.isReady()) return;
        var pos = cell.getPos();
        double distanceSq = camera.getPos().squaredDistanceTo(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        int count = BUDGET.claim(removed, distanceSq, DescentConfig.microDebrisRange, limit(client), size);
        if (count == 0) return;

        // Sample the shared field once per burst. Mix full XYZ explicitly for high cubic worlds.
        Vec3d acceleration = gravity(client.world, Vec3d.ofCenter(pos));
        long seed = 31L * (31L * pos.getX() + pos.getY()) + pos.getZ();
        var random = new SplittableRandom(seed ^ removed ^ cell.geometry().revision());
        for (int i = 0; i < count; ++i) {
            int bit = ChipBudget.sample(removed, i, count);
            int x = bit & 3, y = bit >> 4, z = bit >> 2 & 3;
            var chip = new Chip(client.world, cell, x, y, z, acceleration, random, (i & 1) != 0);
            LIVE[size++] = chip;
            client.particleManager.addParticle(chip);
        }
    }

    private static Vec3d gravity(ClientWorld world, Vec3d point) {
        var field = GravityFields.sample(world, point);
        double step = 9.81 / 400;
        if (field != null) return field.downDir().multiply(step * field.strength());
        double ambient = FlightEnvironment.ambientGravity(world, point.y);
        return ambient > 0 ? new Vec3d(0, -step * ambient, 0) : MoonGravity.relativePull(world, point).multiply(step);
    }

    private static final class Chip extends BlockDustParticle {
        private final Vec3d acceleration;
        private int ttl;

        Chip(ClientWorld world, CarvedBlockEntity cell, int x, int y, int z, Vec3d acceleration,
             SplittableRandom random, boolean dust) {
            super(world, cell.getPos().getX() + .125 + x * .25,
                    cell.getPos().getY() + .125 + y * .25, cell.getPos().getZ() + .125 + z * .25,
                    0, 0, 0, cell.source(), cell.getPos());
            this.acceleration = dust ? acceleration.multiply(.1) : acceleration;
            gravityStrength = 0;
            velocityMultiplier = dust ? .82f : .96f;
            collidesWithWorld = !dust;
            scale = dust ? .018f : .038f;
            setBoundingBoxSpacing(.04f, .04f);
            setVelocity((x - 1.5) * .045 + random.nextDouble(-.05, .05),
                    (y - 1.5) * .045 + random.nextDouble(-.05, .05),
                    (z - 1.5) * .045 + random.nextDouble(-.05, .05));
            maxAge = random.nextInt(7, 13);
            ttl = maxAge + 2;
        }

        // The particle manager may evict or clear its batch without ticking the remaining entries.
        boolean keep(ClientWorld current) { return world == current && isAlive() && --ttl > 0; }

        @Override public void tick() {
            velocityX += acceleration.x;
            velocityY += acceleration.y;
            velocityZ += acceleration.z;
            super.tick();
        }

        @Override public float getSize(float tickDelta) {
            return scale * Math.min(1f, Math.max(0f, (maxAge - age - tickDelta) / 3f));
        }
    }
}
