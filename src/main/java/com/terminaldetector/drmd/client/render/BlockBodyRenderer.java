package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;

public class BlockBodyRenderer extends EntityRenderer<BlockBodyEntity> {
    public BlockBodyRenderer(EntityRendererFactory.Context context) { super(context); }
    @Override public void render(BlockBodyEntity body, float yaw, float delta, MatrixStack matrices,
            VertexConsumerProvider consumers, int light) {
        int heatLight = Math.round(body.reentryHeat() * 15);
        int materialLight = heatLight > LightmapTextureManager.getBlockLightCoordinates(light)
                ? LightmapTextureManager.pack(heatLight, LightmapTextureManager.getSkyLightCoordinates(light)) : light;
        matrices.push();
        var predicted=com.terminaldetector.drmd.client.flight.BoardingClient.bodyView(body,delta);
        if(predicted!=null) {
            var actual=body.getLerpedPos(delta);var position=predicted.position().plus(predicted.rotation().rotate(body.localPivot().minus(body.localCentre())));
            matrices.translate(position.x()-actual.x,position.y()-actual.y,position.z()-actual.z);
        }
        var pose = predicted==null?body.renderRotation(delta):predicted.rotation();
        Quaternionf q = new Quaternionf((float)pose.x(),(float)pose.y(),(float)pose.z(),(float)pose.w());
        matrices.multiply(q);
        var centre = body.localPivot();
        matrices.translate(-centre.x(), -centre.y(), -centre.z());
        for (var cell : body.visibleCells()) {
            matrices.push(); matrices.translate(cell.pos().getX(), cell.pos().getY(), cell.pos().getZ());
            var surface = body.renderSurface(cell);
            if(!surface.isEmpty()) SmoothBodySurface.render(body,cell,surface,matrices,consumers,materialLight);
            else renderFaces(body,cell,matrices,consumers,materialLight);
            matrices.pop();
        }
        matrices.pop();
        super.render(body, yaw, delta, matrices, consumers, light);
    }
    private static void renderFaces(BlockBodyEntity body,BlockBodyEntity.Cell cell,MatrixStack matrices,VertexConsumerProvider consumers,int light) {
        var client=MinecraftClient.getInstance();var model=client.getBlockRenderManager().getModel(cell.state());
        var out=consumers.getBuffer(com.terminaldetector.drmd.client.presentation.Ps1BodyGeometryLayer.select(
                net.minecraft.client.render.RenderLayers.getEntityBlockLayer(cell.state(),false)));
        var random=net.minecraft.util.math.random.Random.create(42);
        for(var face:net.minecraft.util.math.Direction.values()) {
            if(!body.visibleFace(cell.pos(),face))continue;random.setSeed(42);
            for(var quad:model.getQuads(cell.state(),face,random))out.quad(matrices.peek(),quad,1,1,1,1,light,OverlayTexture.DEFAULT_UV);
        }
        random.setSeed(42);
        for(var quad:model.getQuads(cell.state(),null,random))out.quad(matrices.peek(),quad,1,1,1,1,light,OverlayTexture.DEFAULT_UV);
    }
    @Override public Identifier getTexture(BlockBodyEntity body) {
        return Identifier.ofVanilla("textures/atlas/blocks.png");
    }
}
