package com.terminaldetector.drmd.client.light;

import com.terminaldetector.drmd.client.flight.GuidedMissileClient;
import com.terminaldetector.drmd.client.render.MegaBeamViewRenderer;
import com.terminaldetector.drmd.client.render.ProjectileRenderer;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientEntityEvents;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/** World-space emitters aligned with the interpolated client meshes, including during 6DoF roll. */
public final class ProjectileLights {
    private static final TypeFilter<net.minecraft.entity.Entity, ProjectileEntity> SHOTS =
            TypeFilter.instanceOf(ProjectileEntity.class);
    private static final int MAX_SHOTS = 96;
    private static final ArrayList<ProjectileEntity> nearby = new ArrayList<>(MAX_SHOTS);

    private static final int[] ids = new int[MAX_SHOTS];
    private static WeakReference<ClientWorld> owner = new WeakReference<>(null);
    private static long lastTick = Long.MIN_VALUE;
    private static Vec3d origin = Vec3d.ZERO;
    private static int count;

    static {
        // Newly streamed shots should light up even between ticks. Removed IDs are skipped below.
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof ProjectileEntity) lastTick = Long.MIN_VALUE;
        });
    }

    private ProjectileLights() {}

    public static void collect(ClientWorld world, Vec3d eye, float tickDelta, LightCollector lights) {
        if (world == null || !CubicAvailability.onWorldThread(world)) return;
        com.terminaldetector.drmd.client.render.ShotFxRenderer.lights(world, tickDelta, lights);
        com.terminaldetector.drmd.client.render.DragonBeamRenderer.lights(world, tickDelta, lights);
        var beam = MegaBeamViewRenderer.visibleBeam(world, eye);
        if (beam != null) lights.segment(beam.from(), beam.to(), 0x33d9ff, 7f, 1.15f);

        // Reuse candidate IDs between ticks, but interpolate actual positions on every frame.
        if (owner.get() != world || lastTick != world.getTime() || origin.squaredDistanceTo(eye) > 64) {
            refresh(world, eye);
        }
        for (int i = 0; i < count; i++) {
            if (world.getEntityById(ids[i]) instanceof ProjectileEntity shot && visible(shot)) {
                emit(shot, tickDelta, lights);
            }
        }
    }

    private static void refresh(ClientWorld world, Vec3d eye) {
        // Query loaded sections only. If a barrage fills the buffer, reserve it for nearby emitters
        // first so section iteration order cannot starve the area around the camera.
        Box near = new Box(eye, eye).expand(20);
        try {
            world.collectEntitiesByType(SHOTS, near, ProjectileLights::visible, nearby, MAX_SHOTS);
            if (nearby.size() < MAX_SHOTS) {
                world.collectEntitiesByType(SHOTS, new Box(eye, eye).expand(64),
                        e -> !near.intersects(e.getBoundingBox()) && visible(e), nearby, MAX_SHOTS);
            }
            count = nearby.size();
            for (int i = 0; i < count; i++) ids[i] = nearby.get(i).getId();
            if (owner.get() != world) owner = new WeakReference<>(world);
            origin = eye;
            lastTick = world.getTime();
        } finally {
            nearby.clear(); // The render-thread scratch list must never retain an unloaded world.
        }
    }

    private static boolean visible(ProjectileEntity shot) {
        if (!shot.isAlive() || GuidedMissileClient.isCameraProjectile(shot.getId())) return false;
        return switch (shot.getMeshKind()) {
            case ProjectileEntity.MESH_BOLT, ProjectileEntity.MESH_ROCKET, ProjectileEntity.MESH_ORB -> true;
            default -> false;
        };
    }

    private static void emit(ProjectileEntity shot, float tickDelta, LightCollector lights) {
        Vec3d head = shot.getLerpedPos(tickDelta);
        int rgb = shot.getColorRgb() & 0xffffff;
        float scale = shot.getVisualScale();
        float size = MathHelper.clamp(scale, .5f, 2f);
        switch (shot.getMeshKind()) {
            case ProjectileEntity.MESH_ROCKET -> {
                // The tracked colour selects a casing material. The motor itself always glows amber.
                Vec3d direction = ProjectileRenderer.missileDirection(shot.getVisualVelocity());
                Vec3d motor = head.add(ProjectileRenderer.exhaustOffset(scale, direction));
                lights.point(motor, ProjectileRenderer.EXHAUST_RGB, 6f + 1.5f * size, 1.05f);
            }
            case ProjectileEntity.MESH_BOLT -> {
                Vec3d velocity = shot.getVisualVelocity();
                double speed = velocity.length();
                double length = ProjectileRenderer.boltLength(speed, shot.age + tickDelta);
                float radius = 4f + 2f * size;
                if (speed < 1e-4 || length <= 1e-4) {
                    lights.point(head, rgb, radius, .85f);
                } else {
                    // Use only the actual ribbon. Joining previous and current coordinates across a
                    // teleport would light the entire gap between portals.
                    lights.segment(head.add(velocity.multiply(-length / speed)), head, rgb, radius, .85f);
                }
            }
            case ProjectileEntity.MESH_ORB -> lights.point(head, rgb, 5f + 2f * size, .9f);
        }
    }
}
