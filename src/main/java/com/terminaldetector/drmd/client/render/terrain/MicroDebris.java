package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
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
    private static final ChipBursts<CarvedBlockEntity> BURSTS = new ChipBursts<>(CarvedBlockEntity[]::new);
    private static int size, contacts;

    private MicroDebris() {}

    public static void register() {
        CarvedDebris.bindClient(MicroDebris::queue);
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
        BURSTS.clear();
        while (size > 0) remove(size - 1);
        BUDGET.beginTick();
    }

    private static void remove(int index) {
        if (LIVE[index].contact) --contacts;
        LIVE[index].markDead();
        LIVE[index] = LIVE[--size];
        LIVE[size] = null;
    }

    private static void tick(MinecraftClient client) {
        BUDGET.beginTick(client.getCurrentFps(), BURSTS.size());
        if (size == 0 && BURSTS.size() == 0) return;
        if (client.world == null || client.player == null) {
            clear();
            return;
        }
        if (client.isPaused()) {
            BURSTS.clear();
            return;
        }
        int limit = limit(client);
        var camera = client.gameRenderer.getCamera();
        if (!camera.isReady() || limit <= 0) {
            clear();
            return;
        }
        int radius = DescentConfig.microDebrisRange;
        // The camera can move far more than a chip during one 6DoF step. Retire stale
        // contacts before admitting new cuts, even on ticks with no network deltas.
        int retainedContacts = 0;
        for (int i = size - 1; i >= 0; --i) {
            var chip = LIVE[i];
            if (i >= limit || !chip.keep(client.world, camera.getPos(), radius, retainedContacts)) remove(i);
            else if (chip.contact) ++retainedContacts;
        }
        if (BURSTS.size() == 0) return;
        try {
            for (int i = 0; i < BURSTS.size() && size < limit; ++i) {
                var cell = BURSTS.owner(i);
                if (cell.getWorld() != client.world || cell.isRemoved() || cell.thermalReadOnly()) continue;
                var pos = cell.getPos();
                double distanceSq = camera.getPos().squaredDistanceTo(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
                long lost = BURSTS.lost(i, cell.mask());
                int count = BUDGET.claim(lost, distanceSq, DescentConfig.microDebrisRange, limit, size);
                if (count > 0) emit(client, cell, lost, distanceSq, count);
            }
        } finally {
            BURSTS.clear();
        }
    }

    private static void queue(CarvedBlockEntity cell, long removed) {
        var client = MinecraftClient.getInstance();
        if (!client.isOnThread() || client.world == null || cell.getWorld() != client.world
                || client.player == null || client.isPaused() || limit(client) <= 0) return;
        var camera = client.gameRenderer.getCamera();
        if (!camera.isReady()) return;
        var pos = cell.getPos();
        double distanceSq = camera.getPos().squaredDistanceTo(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        int radius = DescentConfig.microDebrisRange;
        if (!(distanceSq < radius * radius)) return;
        var source = cell.source();
        if (CarvedBlock.materialProfile(source)==RigidMaterial.DEFAULT && !source.isIn(BlockTags.BASE_STONE_OVERWORLD)
                && !source.isIn(BlockTags.BASE_STONE_NETHER) && !source.isIn(BlockTags.DIRT)
                && !source.isIn(BlockTags.SHOVEL_MINEABLE)) return;
        BURSTS.offer(cell, removed, distanceSq);
    }

    private static void emit(MinecraftClient client, CarvedBlockEntity cell, long removed, double distanceSq, int count) {
        var pos = cell.getPos();
        // Sample the shared field once per burst. Mix full XYZ explicitly for high cubic worlds.
        Vec3d acceleration = gravity(client.world, Vec3d.ofCenter(pos));
        long seed = 31L * (31L * pos.getX() + pos.getY()) + pos.getZ();
        var random = new SplittableRandom(seed ^ removed ^ cell.geometry().revision());
        long remaining = cell.mask();
        var kind=CarvedBlock.materialProfile(cell.source()).fracture();
        for (int i = 0; i < count; ++i) {
            int bit = ChipBudget.sample(removed, i, count);
            boolean dust=switch(kind) {
                case SHARD, CLEAVE, DENT -> false;
                case CRUMBLE -> i%3!=0;
                default -> (i&1)!=0;
            };
            boolean contact = BUDGET.allowContact(distanceSq, DescentConfig.microDebrisRange, contacts, dust);
            var chip = new Chip(client.world, cell, bit, remaining, acceleration, random, dust, contact, kind);
            if (contact) ++contacts;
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
        private final boolean contact;
        private final float spin;
        private int ttl;

        Chip(ClientWorld world, CarvedBlockEntity cell, int bit, long remaining, Vec3d acceleration,
             SplittableRandom random, boolean dust, boolean contact, RigidMaterial.Fracture kind) {
            super(world, cell.getPos().getX() + .125 + (bit & 3) * .25,
                    cell.getPos().getY() + .125 + (bit >> 4) * .25, cell.getPos().getZ() + .125 + (bit >> 2 & 3) * .25,
                    0, 0, 0, cell.source(), cell.getPos());
            this.acceleration = dust ? acceleration.multiply(.1) : acceleration;
            gravityStrength = 0;
            boolean timber=kind==RigidMaterial.Fracture.SPLINTER;
            boolean brittle=kind==RigidMaterial.Fracture.SHARD || kind==RigidMaterial.Fracture.CLEAVE;
            velocityMultiplier = dust ? .82f : timber ? .90f : .96f;
            spin = dust ? 0 : (float) random.nextDouble(-1, 1) * (timber ? .55f : brittle ? .43f : .22f);
            collidesWithWorld = this.contact = contact;
            scale = dust ? .018f : brittle ? .024f : timber ? .043f : .038f;
            setBoundingBoxSpacing(.04f, .04f);
            setVelocity(ChipBudget.impulse(remaining, bit, 1, random.nextDouble(-.05, .05)),
                    ChipBudget.impulse(remaining, bit, 16, random.nextDouble(-.05, .05)),
                    ChipBudget.impulse(remaining, bit, 4, random.nextDouble(-.05, .05)));
            maxAge = random.nextInt(7, 13);
            ttl = maxAge + 2;
        }

        // The particle manager may evict or clear its batch without ticking the remaining entries.
        boolean keep(ClientWorld current, Vec3d camera, int radius, int retainedContacts) {
            if (world != current || !isAlive() || --ttl <= 0) return false;
            double distanceSq = camera.squaredDistanceTo(x, y, z);
            return distanceSq < radius * radius && (!contact
                    || BUDGET.allowContact(distanceSq, radius, retainedContacts, false));
        }

        @Override public void tick() {
            // ParticleManager may invoke a particle once before dropping its dead entry.
            if (dead) return;
            prevAngle = angle;
            angle += spin;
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
