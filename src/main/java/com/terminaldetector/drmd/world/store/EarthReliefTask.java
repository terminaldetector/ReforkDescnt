package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.DescentMod;
import net.minecraft.server.world.ServerWorld;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.PlanetCoast;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import java.util.concurrent.FutureTask;

/** Owned and polled by the server thread. The worker only sees the seeded density graph. */
final class EarthReliefTask {
    private FutureTask<EarthRelief> job;
    private EarthRelief result;
    private boolean failed;

    EarthRelief poll(ServerWorld world) {
        if (result != null || failed) return result;
        if (job == null) {
            var noise = world.getChunkManager().getNoiseConfig();
            var scale = PlanetScale.of(world);
            if (scale != null) {
                long salt = PlanetCoast.seed(noise);
                job = new FutureTask<>(() -> EarthRelief.coast(scale,salt));
            } else {
                var density = noise.getNoiseRouter().finalDensity();
                job = new FutureTask<>(() -> EarthRelief.sample((x, y, z) ->
                        density.sample(new DensityFunction.UnblendedNoisePos(x, y, z))));
            }
            Thread.ofPlatform().name("drmd-earth-relief").daemon().priority(Thread.MIN_PRIORITY).start(job);
        } else if (job.isDone()) {
            try {
                result = job.resultNow();
            } catch (IllegalStateException failure) {
                failed = true;
                DescentMod.LOGGER.warn("Earth relief unavailable", job.exceptionNow());
            }
            job = null;
        }
        return result;
    }

    void clear() {
        if (job != null) job.cancel(true);
        job = null;
        result = null;
        failed = false;
    }
}
