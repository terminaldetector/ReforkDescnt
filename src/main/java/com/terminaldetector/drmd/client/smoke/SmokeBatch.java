package com.terminaldetector.drmd.client.smoke;

import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Fixed-size client snapshot buffers. Interpolation and draw sorting never modify wire data. */
final class SmokeBatch {
    static final class Cloud {
        long id;
        double fromX, fromY, fromZ, toX, toY, toZ;
        float fromRadius, radius, fromDensity, density;
        int color;
        boolean conceals, arriving;

        // Scratch for this pass only, always camera-relative.
        float x, y, z, size, alpha;
        double depth;

        float radiusAt(float blend) { return MathHelper.lerp(blend, fromRadius, radius); }
        float densityAt(float blend) { return MathHelper.lerp(blend, fromDensity, density); }

        double worldX(float blend) { return MathHelper.lerp(blend, fromX, toX); }
        double worldY(float blend) { return MathHelper.lerp(blend, fromY, toY); }
        double worldZ(float blend) { return MathHelper.lerp(blend, fromZ, toZ); }
    }

    private Cloud[] active = slots(), spare = slots();
    private final Cloud[] draw = new Cloud[SmokeSystem.MAX_VISIBLE];
    private final Cloud[] cover = new Cloud[SmokeSystem.MAX_VISIBLE];
    private int count, drawn, covering;

    private static Cloud[] slots() {
        Cloud[] slots = new Cloud[SmokeSystem.MAX_VISIBLE];
        for (int i = 0; i < slots.length; ++i) slots[i] = new Cloud();
        return slots;
    }

    void clear() { count = drawn = covering = 0; }
    boolean hasCover() { return covering > 0; }
    int size() { return count; }
    Cloud get(int index) { return active[index]; }

    private static Cloud find(Cloud[] slots, int count, long id) {
        for (int i = 0; i < count; i++) if (slots[i].id == id) return slots[i];
        return null;
    }

    void replace(List<SmokeSystem.Sample> samples, float blend) {
        replace(samples, blend, true);
    }

    void replace(List<SmokeSystem.Sample> samples, float blend, boolean decorative) {
        int n = 0;
        for (int i = 0; i < Math.min(samples.size(), spare.length); i++) {
            var sample = samples.get(i);
            if (!decorative && !sample.conceals()) continue;
            var pos = sample.position();
            if (!Double.isFinite(pos.lengthSquared()) || !Float.isFinite(sample.radius()) ||
                    !Float.isFinite(sample.density()) || sample.radius() <= 0 || sample.density() <= 0) continue;
            var previous = find(active, count, sample.id());
            var slot = find(spare, n, sample.id());
            if (slot == null) slot = spare[n++];
            slot.id = sample.id();
            slot.fromX = previous == null ? pos.x : previous.worldX(blend);
            slot.fromY = previous == null ? pos.y : previous.worldY(blend);
            slot.fromZ = previous == null ? pos.z : previous.worldZ(blend);
            slot.toX = pos.x;
            slot.toY = pos.y;
            slot.toZ = pos.z;
            slot.radius = Math.min(24f, sample.radius());
            slot.density = Math.min(1f, sample.density());
            slot.fromRadius = previous == null ? slot.radius : previous.radiusAt(blend);
            slot.fromDensity = previous == null ? slot.density : previous.densityAt(blend);
            slot.color = sample.color();
            slot.conceals = sample.conceals();
            slot.arriving = previous == null;
        }
        var old = active;
        active = spare;
        spare = old;
        count = n;
        drawn = covering = 0;
        // Deduplicated, stable order. Pure exhaust has no client sensor work between packets.
        for (int i = 0; i < count; i++) if (active[i].conceals) cover[covering++] = active[i];
    }

    float obscurity(Vec3d eye, float blend) {
        float sum = 0;
        for (int i = 0; i < covering; i++) {
            var cloud = cover[i];
            double radius = cloud.radiusAt(blend) * 2;
            double dx = cloud.worldX(blend) - eye.x;
            double dy = cloud.worldY(blend) - eye.y;
            double dz = cloud.worldZ(blend) - eye.z;
            double distanceSq = dx * dx + dy * dy + dz * dz;
            if (distanceSq >= radius * radius) continue;
            sum += cloud.densityAt(blend) * (1f - (float) (Math.sqrt(distanceSq) / radius));
            if (sum >= .85f) return .85f;
        }
        return sum;
    }

    void beginDraw() { drawn = 0; }
    int drawCount() { return drawn; }
    Cloud puff(int index) { return draw[index]; }

    // Insert references back-to-front. Keep the original nearest-first snapshot order for budgets.
    void add(Cloud cloud, double depth, float x, float y, float z, float size, float alpha) {
        cloud.depth = depth;
        cloud.x = x;
        cloud.y = y;
        cloud.z = z;
        cloud.size = size;
        cloud.alpha = alpha;
        int i = drawn++;
        while (i > 0 && draw[i - 1].depth < depth) {
            draw[i] = draw[i - 1];
            i--;
        }
        draw[i] = cloud;
    }
}
