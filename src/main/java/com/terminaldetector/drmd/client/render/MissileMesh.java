package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.weapon.projectile.MissileAppearance;
import com.terminaldetector.drmd.client.render.FlatObjMesh.Face;
import com.terminaldetector.drmd.client.render.FlatObjMesh.Vertex;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;

/** The bundled UV-mapped, flat-shaded missile master. Its origin is the collision sweep's nose. */
final class MissileMesh {
    private static final Identifier TEXTURE = Identifier.of("drmd", "textures/item/missile_material.png");
    private static final String ASSET = "/assets/drmd/models/projectile/missile_master.obj";
    static final float TAIL = -1.86f;
    private static final Face[] FACES = FlatObjMesh.load(ASSET);

    private MissileMesh() {}

    static void draw(MatrixStack.Entry entry, VertexConsumerProvider consumers, float scale,
                     MissileAppearance appearance, int light, int overlay) {
        var buffer = consumers.getBuffer(RenderLayer.getEntitySolid(TEXTURE));
        float width = scale * appearance.width();
        for (Face face : FACES) {
            int color = face.material().equals("accent") ? 0xff000000 | appearance.rgb() : 0xffffffff;
            for (Vertex vertex : face.vertices()) {
                drawVertex(buffer, entry, vertex, width, scale, color, light, overlay, face);
            }
        }
    }

    /** Baked quads for Minecraft's ordinary held/ground/fixed item render path. */
    static List<BakedQuad> bakeItem(Sprite sprite, MissileAppearance appearance) {
        var quads = new ArrayList<BakedQuad>(FACES.length);
        int stride = VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL.getVertexSizeByte() / Integer.BYTES;
        float itemScale = .45f;
        for (Face face : FACES) {
            Direction facing = Direction.getFacing(face.nx(), face.ny(), face.nz());
            int[] data = new int[4 * stride];
            for (int i = 0; i < face.vertices().length; i++) {
                Vertex vertex = face.vertices()[i];
                var position = vertex.position();
                int offset = i * stride;
                data[offset] = Float.floatToRawIntBits(.5f + position.x() * itemScale * appearance.width());
                data[offset + 1] = Float.floatToRawIntBits(.5f + position.y() * itemScale * appearance.width());
                data[offset + 2] = Float.floatToRawIntBits(.5f + (position.z() - TAIL * .5f) * itemScale);
                data[offset + 3] = 0xffffffff;
                data[offset + 4] = Float.floatToRawIntBits(sprite.getFrameU(vertex.uv().u()));
                data[offset + 5] = Float.floatToRawIntBits(sprite.getFrameV(vertex.uv().v()));
                data[offset + 7] = packedNormal(face);
            }
            quads.add(new BakedQuad(data, face.material().equals("accent") ? 0 : -1, facing, sprite, true));
        }
        return List.copyOf(quads);
    }

    private static int packedNormal(Face face) {
        return (Math.round(face.nx() * 127) & 255) | (Math.round(face.ny() * 127) & 255) << 8
                | (Math.round(face.nz() * 127) & 255) << 16;
    }

    private static void drawVertex(VertexConsumer buffer, MatrixStack.Entry entry, Vertex vertex,
                                   float width, float length, int color, int light, int overlay, Face face) {
        var position = vertex.position();
        buffer.vertex(entry.getPositionMatrix(), position.x() * width, position.y() * width, position.z() * length)
                .color(color).texture(vertex.uv().u(), vertex.uv().v()).overlay(overlay).light(light)
                .normal(entry, face.nx(), face.ny(), face.nz());
    }

}
