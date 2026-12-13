package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.ai.DroneFlightDetail;
import com.terminaldetector.drmd.entity.mob.SubspaceFormEntity;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Vector3f;

import java.util.ArrayList;

/** Free-floating nested prisms. The lit point is always the direction of the dive (+Z). */
public final class SubspaceFormRenderer extends EntityRenderer<SubspaceFormEntity> {
    private static final Identifier WHITE = Identifier.ofVanilla("textures/misc/white.png");

    private enum Finish { GRAPHITE, PLATE, EDGE, SIGNAL, TIP }

    // Cross sections in the local XY plane, ordered from stern to nose. The offset
    // sweeps a section radially without warping the flat faces between sections.
    private record Section(float z, float offset, float rx, float ry, Finish finish) {
        Vector3f point(int i, int count) {
            double angle = i * (2 * Math.PI / count);
            return new Vector3f(rx * (float) Math.cos(angle), offset + ry * (float) Math.sin(angle), z);
        }
    }

    private static final Face[] CORE = loft(6,
            new Section(-.54f, 0, .08f, .08f, Finish.SIGNAL),
            new Section(-.42f, 0, .16f, .16f, Finish.GRAPHITE),
            new Section(-.28f, 0, .13f, .13f, Finish.SIGNAL),
            new Section(-.11f, 0, .25f, .25f, Finish.PLATE),
            new Section( .06f, 0, .25f, .25f, Finish.GRAPHITE),
            new Section( .10f, 0, .24f, .24f, Finish.SIGNAL),
            new Section( .22f, 0, .13f, .13f, Finish.EDGE),
            new Section( .40f, 0, .09f, .09f, Finish.SIGNAL),
            new Section( .59f, 0, .015f, .015f, Finish.TIP));
    private static final Face[] VANE = loft(4,
            new Section(-.45f, .54f, .015f, .02f, Finish.SIGNAL),
            new Section(-.34f, .51f, .062f, .07f, Finish.SIGNAL),
            new Section(-.07f, .44f, .144f, .18f, Finish.GRAPHITE),
            new Section( .01f, .44f, .144f, .18f, Finish.EDGE),
            new Section( .05f, .44f, .130f, .16f, Finish.SIGNAL),
            new Section( .27f, .39f, .085f, .11f, Finish.PLATE),
            new Section( .50f, .28f, .012f, .02f, Finish.EDGE));
    private static final Face[] SEAL = loft(4,
            new Section(-.06f, .65f, .12f, .03f, Finish.GRAPHITE),
            new Section(    0, .65f, .18f, .07f, Finish.EDGE),
            new Section( .05f, .65f, .16f, .05f, Finish.SIGNAL));
    private static final Face[] SPLINTER = loft(4,
            new Section(-.36f, .52f, .01f, .01f, Finish.SIGNAL),
            new Section(-.21f, .54f, .06f, .07f, Finish.SIGNAL),
            new Section( .23f, .51f, .015f, .02f, Finish.PLATE));

    public SubspaceFormRenderer(EntityRendererFactory.Context context) {
        super(context);
        shadowRadius = .38f;
    }

    @Override public Identifier getTexture(SubspaceFormEntity entity) {
        return WHITE;
    }

    @Override public void render(SubspaceFormEntity entity, float yaw, float delta, MatrixStack matrices,
                                 VertexConsumerProvider consumers, int light) {
        if (!entity.isInvisible()) {
            float heading = MathHelper.lerpAngleDegrees(delta, entity.prevYaw, entity.getYaw());
            float pitch = MathHelper.lerp(delta, entity.prevPitch, entity.getPitch());
            float scale = entity.getScale();
            matrices.push();
            matrices.translate(0, entity.getHeight() * .5, 0);
            matrices.multiply(FlightEnemyPose.rotation(heading, pitch, entity.roll(delta)));
            matrices.scale(scale, scale, scale);
            var vertices = consumers.getBuffer(RenderLayer.getEntityCutout(WHITE));
            drawForm(entity, delta, matrices, vertices, light);
            matrices.pop();
        }
        super.render(entity, yaw, delta, matrices, consumers, light);
    }

    private void drawForm(SubspaceFormEntity entity, float delta, MatrixStack matrices,
                          VertexConsumer vertices, int light) {
        boolean boss = entity.boss();
        boolean close = DroneFlightDetail.showSmallHullDetails(dispatcher.getSquaredDistanceToCamera(entity));
        int phase = entity.phase();
        boolean powered = entity.isAlive() && !entity.isAiDisabled();
        float age = entity.isAiDisabled() ? 0 : entity.age + delta;
        int ticks = entity.chargeTicks();
        float charge = entity.dashing() ? 1 : ticks <= 0 ? 0
                : MathHelper.clamp((20 - ticks + delta) / 20f, 0, 1);
        if (!powered) charge = 0;
        float collapse = entity.deathTime == 0 ? 0 : Math.min(.99f, (entity.deathTime + delta) / 20f);
        float spin = (age * (boss ? 1.5f : 2.5f) + entity.getId() * 37f) % 360;
        int hue = !boss ? 0xff27efe9 : switch (phase) {
            case 1 -> 0xffce73ff;
            case 2 -> 0xffffb82d;
            default -> 0xffff394e;
        };
        int signal = ColorHelper.Argb.lerp(charge * charge, hue, 0xffffffff);
        if (!powered) signal = 0xff303349;
        int plate = entity.hurtTime > 5 ? 0xffdd5340 : boss ? 0xff655294 : 0xff366487;
        var skin = new Skin(plate, signal, light, powered);

        // The core advances as the articulated tips converge. Their tips remain
        // inside the 0.75-block radius for any pitch, roll or hinge angle.
        matrices.push();
        matrices.translate(0, 0, .123f * charge);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-spin));
        float size = 1 - collapse;
        matrices.scale(size, size, size);
        skin.draw(CORE, vertices, matrices.peek());
        matrices.pop();

        int vanes = boss ? 6 : 3;
        for (int i = 0; i < vanes; i++) {
            // Alternating hinges split in the second phase. The third phase
            // spreads all six before they lock to the same forward alignment.
            float open = switch (phase) {
                case 2 -> (i & 1) == 0 ? -19 : 6;
                case 3 -> -24;
                default -> -5;
            };
            float tilt = MathHelper.lerp(charge, open + 4 * MathHelper.sin(age * .12f), 19);
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(i * (360f / vanes) + spin));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(tilt + 80 * collapse));
            matrices.scale(size, size, size);
            skin.draw(VANE, vertices, matrices.peek());
            matrices.pop();
        }
        if (boss) {
            // Preserve the broken polygonal crown at distance, even during a dive.
            orbit(SEAL, 9, -spin * 2, charge * .22f - .11f, size, skin, vertices, matrices);
        }
        if (close) {
            orbit(SPLINTER, vanes, spin + 180f / vanes, -.08f * charge, size, skin, vertices, matrices);
        }
    }

    private static void orbit(Face[] mesh, int count, float angle, float z, float scale,
                              Skin skin, VertexConsumer vertices, MatrixStack matrices) {
        matrices.push();
        matrices.translate(0, 0, z);
        matrices.scale(scale, scale, scale);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angle));
        var step = RotationAxis.POSITIVE_Z.rotationDegrees(360f / count);
        for (int i = 0; i < count; i++) {
            skin.draw(mesh, vertices, matrices.peek());
            matrices.multiply(step);
        }
        matrices.pop();
    }

    private record Skin(int plate, int signal, int light, boolean powered) {
        void draw(Face[] mesh, VertexConsumer vertices, MatrixStack.Entry pose) {
            for (Face face : mesh) {
                int color = switch (face.finish) {
                    case GRAPHITE -> 0xff211d39;
                    case PLATE -> plate;
                    case EDGE -> 0xffa19ccc;
                    case SIGNAL -> signal;
                    case TIP -> powered ? 0xffeeffff : signal;
                };
                boolean lit = powered && (face.finish == Finish.SIGNAL || face.finish == Finish.TIP);
                int packed = lit ? LightmapTextureManager.MAX_LIGHT_COORDINATE : light;
                face.vertex(vertices, pose, face.a, color, packed, 0, 1);
                face.vertex(vertices, pose, face.b, color, packed, 1, 1);
                face.vertex(vertices, pose, face.c, color, packed, 1, 0);
                face.vertex(vertices, pose, face.d, color, packed, 0, 0);
            }
        }
    }

    private record Face(Vector3f a, Vector3f b, Vector3f c, Vector3f d, Finish finish, Vector3f normal) {
        Face(Vector3f a, Vector3f b, Vector3f c, Vector3f d, Finish finish) {
            this(a, b, c, d, finish, new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a)).normalize());
        }

        void vertex(VertexConsumer out, MatrixStack.Entry pose, Vector3f p, int color, int light, float u, float v) {
            out.vertex(pose, p.x, p.y, p.z).color(color).texture(u, v)
                    .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(pose, normal.x, normal.y, normal.z);
        }
    }

    // Bake shared meshes once. The front and rear caps use triangle fans in the
    // same quad stream so the entire form can stay in a single opaque batch.
    private static Face[] loft(int count, Section... sections) {
        var faces = new ArrayList<Face>();
        Section start = sections[0], end = sections[sections.length - 1];
        var rear = new Vector3f(0, start.offset, start.z);
        var nose = new Vector3f(0, end.offset, end.z);
        for (int i = 0; i < count; i++) {
            Vector3f a = start.point(i, count), b = start.point(i + 1, count);
            faces.add(new Face(rear, b, a, a, start.finish));
            for (int j = 1; j < sections.length; j++) {
                Section next = sections[j];
                Vector3f c = next.point(i + 1, count), d = next.point(i, count);
                faces.add(new Face(a, b, c, d, next.finish));
                a = d;
                b = c;
            }
            faces.add(new Face(nose, a, b, b, end.finish));
        }
        return faces.toArray(Face[]::new);
    }
}
