package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.entity.model.ReactorCoreModel;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.orbit.HaloCitadel;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCycle;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

/** Two flywheels in the clear annulus of the Halo generator hall.
 * The hub, coils and injectors remain ordinary destructible block models. */
final class HaloReactorRenderer {
    private HaloReactorRenderer() {}

    static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(HaloReactorRenderer::draw);
    }

    private static void draw(WorldRenderContext ctx) {
        var world = ctx.world();
        if (world == null || ctx.matrixStack() == null || ctx.consumers() == null) return;
        var scale = PlanetScale.of(world);
        if (scale == null) return;
        var pos = HaloCitadel.auxiliaryCore(scale);
        var offset = Vec3d.ofCenter(pos).subtract(ctx.camera().getPos());
        if (offset.lengthSquared() > 96*96) return;
        var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if (state == null || !state.isOf(ModWorldBlocks.REACTOR_CORE)) return;
        int stage = state.get(ReactorCoreBlock.STAGE);
        boolean critical = stage == ReactorCycle.CRITICAL;
        if (!critical && stage != ReactorCycle.STATION) return;

        var matrices = ctx.matrixStack();
        matrices.push();
        matrices.translate(offset.x, offset.y, offset.z);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(90));
        matrices.scale(2.75f, 2.75f, 2.75f);
        var out = ctx.consumers().getBuffer(RenderLayer.getEntitySolid(ReactorCoreModel.TEXTURE));
        float ticks = (world.getTime() % 24000) + ctx.tickCounter().getTickDelta(false);
        ReactorCoreModel.rings(matrices, out, LightmapTextureManager.pack(11, 0), ticks,
                critical ? ReactorCoreModel.ALARM : ReactorCoreModel.VIOLET, critical);
        matrices.pop();
    }
}
