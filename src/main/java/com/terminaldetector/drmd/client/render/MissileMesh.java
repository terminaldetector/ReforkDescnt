package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.weapon.projectile.MissileAppearance;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The bundled UV-mapped, flat-shaded missile master. Its origin is the collision sweep's nose. */
final class MissileMesh {
    private static final Identifier TEXTURE = Identifier.of("drmd", "textures/item/missile_material.png");
    private static final String ASSET = "/assets/drmd/models/projectile/missile_master.obj";
    static final float TAIL = -1.86f;
    private static final Face[] FACES = load();

    private record Position(float x, float y, float z) {}
    private record UV(float u, float v) {}
    private record Vertex(Position position, UV uv) {}
    private record Face(Vertex[] vertices, float nx, float ny, float nz, boolean accent) {}

    private MissileMesh() {}

    static void draw(MatrixStack.Entry entry, VertexConsumerProvider consumers, float scale,
                     MissileAppearance appearance, int light, int overlay) {
        var buffer = consumers.getBuffer(RenderLayer.getEntitySolid(TEXTURE));
        float width = scale * appearance.width();
        for (Face face : FACES) {
            int color = face.accent ? 0xff000000 | appearance.rgb() : 0xffffffff;
            for (Vertex vertex : face.vertices) {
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
            Direction facing = Direction.getFacing(face.nx, face.ny, face.nz);
            int[] data = new int[4 * stride];
            for (int i = 0; i < face.vertices.length; i++) {
                Vertex vertex = face.vertices[i];
                var position = vertex.position;
                int offset = i * stride;
                data[offset] = Float.floatToRawIntBits(.5f + position.x * itemScale * appearance.width());
                data[offset + 1] = Float.floatToRawIntBits(.5f + position.y * itemScale * appearance.width());
                data[offset + 2] = Float.floatToRawIntBits(.5f + (position.z - TAIL * .5f) * itemScale);
                data[offset + 3] = 0xffffffff;
                data[offset + 4] = Float.floatToRawIntBits(sprite.getFrameU(vertex.uv.u));
                data[offset + 5] = Float.floatToRawIntBits(sprite.getFrameV(vertex.uv.v));
                data[offset + 7] = packedNormal(face);
            }
            quads.add(new BakedQuad(data, face.accent ? 0 : -1, facing, sprite, true));
        }
        return List.copyOf(quads);
    }

    private static int packedNormal(Face face) {
        return (Math.round(face.nx * 127) & 255) | (Math.round(face.ny * 127) & 255) << 8
                | (Math.round(face.nz * 127) & 255) << 16;
    }

    private static void drawVertex(VertexConsumer buffer, MatrixStack.Entry entry, Vertex vertex,
                                   float width, float length, int color, int light, int overlay, Face face) {
        var position = vertex.position;
        buffer.vertex(entry.getPositionMatrix(), position.x * width, position.y * width, position.z * length)
                .color(color).texture(vertex.uv.u, vertex.uv.v).overlay(overlay).light(light)
                .normal(entry, face.nx, face.ny, face.nz);
    }

    /** Import the deliberately small OBJ subset supplied by the missile master. */
    private static Face[] load() {
        List<Position> positions = new ArrayList<>();
        List<UV> texcoords = new ArrayList<>();
        List<Face> faces = new ArrayList<>();
        boolean accent = false;
        try (var stream = Objects.requireNonNull(MissileMesh.class.getResourceAsStream(ASSET), ASSET);
             var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.trim().split("\\s+");
                switch (fields[0]) {
                    case "v" -> positions.add(new Position(number(fields[1]), number(fields[2]), number(fields[3])));
                    case "vt" -> texcoords.add(new UV(number(fields[1]), 1 - number(fields[2])));
                    case "usemtl" -> accent = fields[1].equals("accent");
                    case "f" -> faces.add(face(positions, texcoords, fields, accent));
                    default -> { }
                }
            }
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException("Invalid missile model " + ASSET, failure);
        }
        if (faces.isEmpty()) throw new IllegalStateException("Empty missile model " + ASSET);
        return faces.toArray(Face[]::new);
    }

    private static Face face(List<Position> positions, List<UV> texcoords, String[] fields, boolean accent) {
        if (fields.length != 4 && fields.length != 5) throw new IllegalArgumentException("Expected a triangle or quad");
        var vertices = new Vertex[4];
        for (int i = 1; i < fields.length; i++) {
            String[] indices = fields[i].split("/");
            vertices[i - 1] = new Vertex(positions.get(Integer.parseInt(indices[0]) - 1),
                    texcoords.get(Integer.parseInt(indices[1]) - 1));
        }
        if (vertices[3] == null) vertices[3] = vertices[2];
        Position a = vertices[0].position, b = vertices[1].position, c = vertices[2].position;
        float abX = b.x - a.x, abY = b.y - a.y, abZ = b.z - a.z;
        float acX = c.x - a.x, acY = c.y - a.y, acZ = c.z - a.z;
        float x = abY * acZ - abZ * acY, y = abZ * acX - abX * acZ, z = abX * acY - abY * acX;
        float magnitude = (float)Math.sqrt(x * x + y * y + z * z);
        if (magnitude < 1e-6f) throw new IllegalArgumentException("Degenerate missile model face");
        return new Face(vertices, x / magnitude, y / magnitude, z / magnitude, accent);
    }

    private static float number(String value) {
        float parsed = Float.parseFloat(value);
        if (!Float.isFinite(parsed)) throw new IllegalArgumentException("Non-finite missile coordinate");
        return parsed;
    }
}
