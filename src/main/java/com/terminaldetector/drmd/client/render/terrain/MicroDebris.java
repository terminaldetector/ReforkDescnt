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
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.Direction;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3f;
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
                if (count > 0) emit(client, Vec3d.ofCenter(pos), cell.source(), cell.mask(), lost,
                        distanceSq, count, cell.geometry().revision(), false);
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
        if (source.getLuminance()==0 && CarvedBlock.materialProfile(source)==RigidMaterial.DEFAULT && !source.isIn(BlockTags.BASE_STONE_OVERWORLD)
                && !source.isIn(BlockTags.BASE_STONE_NETHER) && !source.isIn(BlockTags.DIRT)
                && !source.isIn(BlockTags.SHOVEL_MINEABLE)) return;
        BURSTS.offer(cell, removed, distanceSq);
    }

    /** One material sample for an entire crater. Shares the carved-cell particle and contact budgets. */
    public static void blast(Vec3d origin, BlockState source) {
        var client = MinecraftClient.getInstance();
        if (!client.isOnThread() || client.world == null || client.player == null || client.isPaused()
                || source == null || source.isAir() || source.getBlock() instanceof CarvedBlock
                || !Double.isFinite(origin.lengthSquared())) return;
        var camera = client.gameRenderer.getCamera();
        if (!camera.isReady()) return;
        double distanceSq = camera.getPos().squaredDistanceTo(origin);
        int count = BUDGET.claim(-1L, distanceSq, DescentConfig.microDebrisRange, limit(client), size);
        if (count > 0) emit(client, origin, source, 0, -1L, distanceSq, count, client.world.getTime(), true);
    }

    private static void emit(MinecraftClient client, Vec3d origin, BlockState source, long remaining,
                             long removed, double distanceSq, int count, long revision, boolean blast) {
        var pos = BlockPos.ofFloored(origin);
        // Sample the shared field once per burst. Mix full XYZ explicitly for high cubic worlds.
        Vec3d acceleration = gravity(client.world, origin);
        long seed = 31L * (31L * pos.getX() + pos.getY()) + pos.getZ();
        var random = new SplittableRandom(seed ^ removed ^ revision);
        var kind=CarvedBlock.materialProfile(source).fracture();
        Faces faces=null;
        for (int i = 0; i < count; ++i) {
            int bit = ChipBudget.sample(removed, i, count);
            boolean dust=!blast && switch(kind) {
                case SHARD, CLEAVE, DENT -> false;
                case CRUMBLE -> i%3!=0;
                default -> (i&1)!=0;
            };
            boolean contact = BUDGET.allowContact(distanceSq, DescentConfig.microDebrisRange, contacts, dust);
            if(!dust && faces==null)faces=new Faces(client,source,pos);
            var chip = new Chip(client.world, pos, origin, source, bit, remaining, acceleration, random, dust, contact, kind, blast, faces);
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

    /** Sample the live block model once per burst. Keep atlas animation and the
     * particle's biome tint, without querying the model during every rotation. */
    private static final class Faces {
        private static final Direction[] DIRECTIONS=Direction.values();
        private final BakedQuad[] templates=new BakedQuad[6];
        private final Sprite particle,inner;

        Faces(MinecraftClient client,BlockState state,BlockPos pos){
            var model=client.getBlockRenderManager().getModel(state);
            particle=model.getParticleSprite();
            inner=CutSurface.inner(state);
            long seed=state.getRenderingSeed(pos);
            var random=net.minecraft.util.math.random.Random.create(seed);
            for(int side=0;side<6;side++){
                random.setSeed(seed);
                var quads=model.getQuads(state,DIRECTIONS[side],random);
                if(!quads.isEmpty()){
                    var face=quads.getFirst();
                    if(face.getSprite().getAtlasId().equals(particle.getAtlasId()))templates[side]=face;
                }
            }
        }

        float[] fragment(int bit){
            float[] uv=new float[48];
            for(int side=0;side<6;side++){
                var face=templates[side];
                Sprite outer=face==null ? particle : face.getSprite();
                Sprite sprite=inner!=null && ChipUv.interior(bit,side) ? inner : outer;
                float inset=sprite.getAnimationFrameDelta()*.5f;
                for(int i=0;i<4;i++){
                    int at=2*(side*4+i);
                    int grid=ChipUv.grid(bit,side,CellView.EXIT[side*4+3-i]);
                    if(face!=null && ChipUv.baked(face.getVertexData(),side,grid,uv,at)){
                        if(sprite!=outer){
                            uv[at]=sprite.getFrameU(outer.getFrameFromU(uv[at]));
                            uv[at+1]=sprite.getFrameV(outer.getFrameFromV(uv[at+1]));
                        }
                    }else{
                        uv[at]=sprite.getFrameU(inset+(grid&7)*.25f*(1-2*inset));
                        uv[at+1]=sprite.getFrameV(inset+(grid>>>3)*.25f*(1-2*inset));
                    }
                }
            }
            return uv;
        }
    }

    private static final class Chip extends BlockDustParticle {
        private final Vec3d acceleration;
        private final boolean contact;
        private final float spin;
        private int ttl;

        private final Matrix3f rotation;
        private final float[] uv;
        private final float width, height, depth;
        private final int glow;
        private final boolean blast;

        Chip(ClientWorld world, BlockPos pos, Vec3d origin, BlockState source, int bit, long remaining,
             Vec3d acceleration, SplittableRandom random, boolean dust, boolean contact,
             RigidMaterial.Fracture kind, boolean blast, Faces faces) {
            super(world, origin.x + ((bit & 3) - 1.5) * .25,
                    origin.y + ((bit >> 4) - 1.5) * .25, origin.z + ((bit >> 2 & 3) - 1.5) * .25,
                    0, 0, 0, source, pos);
            this.blast = blast;
            glow = source.getLuminance();
            rotation = dust ? null : new Matrix3f();
            uv = dust ? null : faces.fragment(bit);
            this.acceleration = dust ? acceleration.multiply(.1) : acceleration;
            gravityStrength = 0;
            boolean timber=kind==RigidMaterial.Fracture.SPLINTER;
            boolean brittle=kind==RigidMaterial.Fracture.SHARD || kind==RigidMaterial.Fracture.CLEAVE;
            velocityMultiplier = dust ? .82f : timber ? .90f : .96f;
            spin = dust ? 0 : (float) random.nextDouble(-1, 1) * (timber ? .55f : brittle ? .43f : .22f);
            collidesWithWorld = this.contact = contact;
            scale = dust ? .018f : (float)random.nextDouble(.052, .084) * (blast ? 1.4f : 1);
            width = timber ? .45f : 1;
            height = timber ? 1.6f : brittle ? .19f : .72f;
            depth = timber ? .45f : .85f;
            if (!dust) prevAngle = angle = (float)random.nextDouble(Math.PI * 2);
            setBoundingBoxSpacing(.04f, .04f);
            setVelocity(ChipBudget.impulse(remaining, bit, 1, random.nextDouble(-.05, .05)),
                    ChipBudget.impulse(remaining, bit, 16, random.nextDouble(-.05, .05)),
                    ChipBudget.impulse(remaining, bit, 4, random.nextDouble(-.05, .05)));
            if (blast) {
                velocityX *= 3;
                velocityY *= 3;
                velocityZ *= 3;
            }
            maxAge = dust ? random.nextInt(7, 13) : random.nextInt(13, 21);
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

        @Override public int getBrightness(float delta) {
            int light = super.getBrightness(delta);
            int heat = blast && DescentConfig.dynamicLights ? Math.max(0, 15 - age * 2) : 0;
            return (light & ~255) | Math.max(light & 255, Math.max(heat, glow) << 4);
        }

        // Render solid chips as tumbling, textured fragments in the existing terrain batch.
        // Camera coordinates are subtracted before conversion to float, including at orbital heights.
        @Override public void buildGeometry(VertexConsumer out, Camera camera, float delta) {
            if (rotation == null) {
                super.buildGeometry(out, camera, delta);
                return;
            }
            var eye = camera.getPos();
            float dx = (float)(MathHelper.lerp(delta,prevPosX,x) - eye.x);
            float dy = (float)(MathHelper.lerp(delta,prevPosY,y) - eye.y);
            float dz = (float)(MathHelper.lerp(delta,prevPosZ,z) - eye.z);
            float a = MathHelper.lerp(delta,prevAngle,angle);
            float r = getSize(delta);
            if (r <= 0) return;
            var m = rotation.rotationXYZ(a, a*.67f, a*.41f);
            int light = getBrightness(delta);
            for (int side = 0; side < 6; ++side) {
                float nx = side < 2 ? m.m10() : side < 4 ? m.m20() : m.m00();
                float ny = side < 2 ? m.m11() : side < 4 ? m.m21() : m.m01();
                float nz = side < 2 ? m.m12() : side < 4 ? m.m22() : m.m02();
                float sign = (side & 1) == 0 ? -1 : 1;
                if ((nx*dx + ny*dy + nz*dz)*sign >= 0) continue;
                float shade = .78f + .22f * ny * sign;
                for (int i = 0; i < 4; ++i) {
                    int corner = CellView.EXIT[side * 4 + 3 - i];
                    float sx = ((corner & 1) == 0 ? -r : r) * width;
                    float sy = ((corner & 2) == 0 ? -r : r) * height;
                    float sz = ((corner & 4) == 0 ? -r : r) * depth;
                    out.vertex(dx+m.m00()*sx+m.m10()*sy+m.m20()*sz,
                               dy+m.m01()*sx+m.m11()*sy+m.m21()*sz,
                               dz+m.m02()*sx+m.m12()*sy+m.m22()*sz)
                            .texture(uv[side*8+2*i],uv[side*8+2*i+1])
                            .color(red*shade, green*shade, blue*shade, alpha).light(light);
                }
            }
        }

        @Override public float getSize(float tickDelta) {
            return scale * Math.min(1f, Math.max(0f, (maxAge - age - tickDelta) / 3f));
        }
    }
}
