package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.mob.SubspaceFormEntity;
import com.terminaldetector.drmd.world.subspace.SubspacePass;
import net.minecraft.client.render.LightmapTextureManager;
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

/** Open, nested wire prisms. The white point stays on the actual direction of the dive (+Z). */
public final class SubspaceFormRenderer extends EntityRenderer<SubspaceFormEntity> {
    public static final Identifier FILAMENT = Identifier.of("drmd","textures/entity/subspace_filament.png");
    private enum Band { SPINE, RIM, SIGNAL, TIP }
    private record Wire(Vector3f start, Vector3f end, Band band) {}
    private record Section(float z, float offset, float rx, float ry, Band band) {}

    // Each ring and longitudinal edge is baked once, shared by adjacent openings.
    // A zero-radius ring means that the longitudinal wires converge at a single tip.
    private static Wire[] cage(int sides, Section... rings) {
        var mesh = new ArrayList<Wire>();
        Vector3f[] previous = null;
        for (Section ring : rings) {
            var points = new Vector3f[sides];
            for (int i=0; i<sides; i++) {
                double angle = 2*Math.PI*i/sides;
                points[i] = new Vector3f(ring.rx*(float)Math.cos(angle),
                        ring.offset + ring.ry*(float)Math.sin(angle), ring.z);
                if (previous != null)
                    mesh.add(new Wire(previous[i], points[i], ring.band==Band.TIP ? Band.TIP : Band.SPINE));
            }
            if (ring.rx>0 && ring.ry>0)
                for (int i=0; i<sides; i++) mesh.add(new Wire(points[i], points[(i+1)%sides], ring.band));
            previous = points;
        }
        return mesh.toArray(Wire[]::new);
    }

    private static final Wire[] CORE = cage(6,
            new Section(-.54f, 0, 0, 0, Band.SPINE),
            new Section(-.33f, 0, .15f, .15f, Band.SIGNAL),
            new Section(-.10f, 0, .25f, .25f, Band.RIM),
            new Section( .09f, 0, .24f, .24f, Band.SIGNAL),
            new Section( .28f, 0, .12f, .12f, Band.RIM),
            new Section( .59f, 0, 0, 0, Band.TIP));
    private static final Wire[] VANE = cage(4,
            new Section(-.45f, .54f, 0, 0, Band.SPINE),
            new Section(-.07f, .44f, .144f, .18f, Band.RIM),
            new Section( .09f, .43f, .118f, .145f, Band.SIGNAL),
            new Section( .50f, .28f, 0, 0, Band.SIGNAL));
    private static final Wire[] CROWN = cage(4,
            new Section(-.04f, .65f, .18f, .07f, Band.RIM),
            new Section( .05f, .65f, .095f, .04f, Band.SIGNAL));
    private static final Wire[] SPLINTER = cage(3,
            new Section(-.36f, .52f, 0, 0, Band.SPINE),
            new Section(-.21f, .54f, .06f, .07f, Band.SIGNAL),
            new Section( .23f, .51f, 0, 0, Band.SIGNAL));

    // At a distance remove intermediate rings rather than filling in their faces.
    private static final Wire[] FAR_CORE = cage(4,
            new Section(-.54f, 0, 0, 0, Band.SPINE),
            new Section( .08f, 0, .25f, .25f, Band.SIGNAL),
            new Section( .59f, 0, 0, 0, Band.TIP));
    private static final Wire[] FAR_VANE = cage(3,
            new Section(-.45f, .54f, 0, 0, Band.SPINE),
            new Section( .03f, .44f, .144f, .18f, Band.SIGNAL),
            new Section( .50f, .28f, 0, 0, Band.SIGNAL));
    private static final Wire[] FAR_CROWN = cage(4,
            new Section(0, .65f, .18f, .07f, Band.SIGNAL));

    public SubspaceFormRenderer(EntityRendererFactory.Context context) {
        super(context);
        shadowRadius = 0;
    }

    @Override public Identifier getTexture(SubspaceFormEntity entity) {
        return FILAMENT;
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
            // One depth-tested colour-only batch. The beam shader preserves the
            // signal colours independently of world light and the pilot's roll.
            drawForm(entity, delta, matrices, consumers.getBuffer(RenderLayer.getBeaconBeam(FILAMENT,true)));
            matrices.pop();
        }
        super.render(entity, yaw, delta, matrices, consumers, light);
    }

    private void drawForm(SubspaceFormEntity entity, float delta, MatrixStack matrices, VertexConsumer vertices) {
        boolean boss = entity.boss();
        int phase = entity.phase();
        boolean powered = entity.isAlive() && !entity.isAiDisabled();
        float age = entity.isAiDisabled() ? 0 : entity.age + delta;
        int ticks = entity.chargeTicks();
        float charge = entity.dashing() ? 1 : ticks <= 0 ? 0
                : MathHelper.clamp((SubspacePass.WINDUP - ticks + delta) / SubspacePass.WINDUP, 0, 1);
        if (!powered) charge = 0;
        float collapse = entity.deathTime == 0 ? 0 : Math.min(.99f, (entity.deathTime + delta) / 20f);
        float spin = (age * (boss ? 1.5f : 2.5f) + entity.getId() * 37f) % 360;
        float distance = (float)Math.sqrt(dispatcher.getSquaredDistanceToCamera(entity));
        drawModel(matrices, vertices, boss, phase, powered, entity.hurtTime>5, age, charge, collapse,
                spin, distance, entity.getScale());
    }

    /** The inventory uses the same near mesh at rest, without an actor or world camera. */
    public static void drawPreview(MatrixStack matrices, VertexConsumer vertices, boolean boss) {
        drawModel(matrices, vertices, boss, 1, true, false, 0, 0, 0, 0, 5, 1);
    }

    private static void drawModel(MatrixStack matrices, VertexConsumer vertices, boolean boss, int phase,
                                  boolean powered, boolean hurt, float age, float charge, float collapse,
                                  float spin, float distance, float scale) {
        float size = 1 - collapse;
        boolean close = distance < 13*scale;
        int hue = !boss ? 0xff92ff30 : switch (phase) {
            case 1 -> 0xffff44a9;
            case 2 -> 0xffffb527;
            default -> 0xffff3423;
        };
        int accent = !boss ? 0xff55ffdb : switch (phase) {
            case 1 -> 0xffac78ff;
            case 2 -> 0xffff3579;
            default -> 0xffff9f21;
        };
        float pulse = .5f + .5f * MathHelper.sin(age*.18f);
        int spine = ColorHelper.Argb.lerp(pulse*.45f, hue, accent);
        int rim = ColorHelper.Argb.lerp(.28f + charge*.60f, accent, 0xffffffff);
        int signal = ColorHelper.Argb.lerp(charge * charge, hue, 0xffffffff);
        if (hurt) spine=0xffff6656;
        if (!powered) { spine=0xff58436a; rim=0xff967bb5; signal=0xff72618e; }
        float halfWidth = MathHelper.clamp(.0029f*distance, .019f*scale, .080f*scale);
        var ink = new Ink(vertices, spine, rim, signal, powered ? 0xfffefff4 : rim, halfWidth*size);

        matrices.push();
        matrices.translate(0, 0, .123f * charge);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-spin));
        matrices.scale(size, size, size);
        ink.draw(close ? CORE : FAR_CORE, matrices.peek());
        matrices.pop();

        int vanes = boss ? 6 : 3;
        for (int i=0; i<vanes; i++) {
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
            ink.draw(close ? VANE : FAR_VANE, matrices.peek());
            matrices.pop();
        }
        if (boss) orbit(close ? CROWN : FAR_CROWN, 9, -spin * 2, charge * .22f - .11f, size, ink, matrices);
        if (distance < 8*scale)
            orbit(SPLINTER, vanes, spin + 180f / vanes, -.08f * charge, size, ink, matrices);
    }

    private static void orbit(Wire[] mesh, int count, float angle, float z, float scale,
                              Ink ink, MatrixStack matrices) {
        matrices.push();
        matrices.translate(0, 0, z);
        matrices.scale(scale, scale, scale);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angle));
        var step = RotationAxis.POSITIVE_Z.rotationDegrees(360f / count);
        for (int i=0; i<count; i++) {
            ink.draw(mesh, matrices.peek());
            matrices.multiply(step);
        }
        matrices.pop();
    }

    private static final class Ink {
        final VertexConsumer out;
        final int spine, rim, signal, tip;
        final float radius;
        // Scratch vectors belong to the render call. No allocations per edge.
        final Vector3f a=new Vector3f(), b=new Vector3f(), side=new Vector3f(), normal=new Vector3f();

        Ink(VertexConsumer out, int spine, int rim, int signal, int tip, float radius) {
            this.out=out;
            this.spine=spine;
            this.rim=rim;
            this.signal=signal;
            this.tip=tip;
            this.radius=radius;
        }

        void draw(Wire[] mesh, MatrixStack.Entry pose) {
            var matrix=pose.getPositionMatrix();
            for (Wire wire : mesh) {
                matrix.transformPosition(wire.start,a);
                matrix.transformPosition(wire.end,b);
                // Both endpoints are camera-relative. Their cross product is
                // perpendicular to the projected wire for any camera attitude.
                a.cross(b,side);
                if (side.lengthSquared()<1e-12f) continue;
                float width=radius;
                int color=switch (wire.band) {
                    case TIP -> tip;
                    case SIGNAL -> signal;
                    case RIM -> rim;
                    case SPINE -> spine;
                };
                if (wire.band==Band.TIP || wire.band==Band.SIGNAL) width*=1.36f;
                side.normalize(width);
                normal.set(b).sub(a);
                side.cross(normal,normal).normalize();
                // Winding follows side x (b-a), whose normal faces the eye.
                point(a,-1,color,0,0);
                point(a, 1,color,1,0);
                point(b, 1,color,1,1);
                point(b,-1,color,0,1);
            }
        }

        private void point(Vector3f p, float sign, int color, float u, float v) {
            out.vertex(p.x+sign*side.x, p.y+sign*side.y, p.z+sign*side.z)
                    .color(color).texture(u,v).light(LightmapTextureManager.MAX_LIGHT_COORDINATE)
                    .normal(normal.x,normal.y,normal.z);
        }
    }
}
