package com.terminaldetector.drmd.client.render;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Bundled UV-mapped triangles and quads with named material groups. */
final class FlatObjMesh {
    private FlatObjMesh() {}

    record Position(float x, float y, float z) {}
    record UV(float u, float v) {}
    record Vertex(Position position, UV uv) {}
    record Face(Vertex[] vertices, float nx, float ny, float nz, String material, String group) {}

    static Face[] load(String asset) {
        List<Position> positions = new ArrayList<>();
        List<UV> texcoords = new ArrayList<>();
        List<Face> faces = new ArrayList<>();
        String material = "", group = "";
        try (var stream = Objects.requireNonNull(FlatObjMesh.class.getResourceAsStream(asset), asset);
             var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.trim().split("\\s+");
                switch (fields[0]) {
                    case "v" -> positions.add(new Position(number(fields[1]), number(fields[2]), number(fields[3])));
                    case "vt" -> texcoords.add(new UV(number(fields[1]), 1 - number(fields[2])));
                    case "o", "g" -> group = fields[1];
                    case "usemtl" -> material = fields[1];
                    case "f" -> faces.add(face(positions, texcoords, fields, material, group));
                    default -> { }
                }
            }
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException("Invalid OBJ model " + asset, failure);
        }
        if (faces.isEmpty()) throw new IllegalStateException("Empty OBJ model " + asset);
        return faces.toArray(Face[]::new);
    }

    private static Face face(List<Position> positions, List<UV> texcoords, String[] fields, String material, String group) {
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
        if (magnitude < 1e-6f) throw new IllegalArgumentException("Degenerate model face");
        return new Face(vertices, x / magnitude, y / magnitude, z / magnitude, material, group);
    }

    private static float number(String value) {
        float parsed = Float.parseFloat(value);
        if (!Float.isFinite(parsed)) throw new IllegalArgumentException("Non-finite model coordinate");
        return parsed;
    }
}
