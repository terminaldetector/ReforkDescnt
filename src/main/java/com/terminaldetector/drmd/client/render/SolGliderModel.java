package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.entity.ShipWeaponSlot;
import com.terminaldetector.drmd.entity.SolHardpoints;
import com.terminaldetector.drmd.flight.AcceleratorModuleItem;
import com.terminaldetector.drmd.flight.AfterburnerTiers;
import com.terminaldetector.drmd.inventory.DroneArsenal;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.weapon.registry.ArsenalCatalog;
import com.terminaldetector.drmd.world.bombardment.BombardmentItems;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

import java.util.Arrays;

/** Original faceted Sol airframe. The world and inventory draw the same material groups and mounts. */
public final class SolGliderModel {
    private static final Identifier WHITE = Identifier.of("drmd", "textures/entity/sol_material.png");
    private enum Lamp { NONE, FIXED, RING, CORE, THROAT, RESERVE }
    private record Surface(FlatObjMesh.Face face, int tint, Lamp lamp, int grade, int cell) {}

    /** Observers and the equipment preview know the installed grade, never the pilot's energy. */
    record Lights(int reserve, boolean boost, boolean parked) {
        static final Lights PREVIEW = new Lights(0, false, false);
        static final Lights PARKED = new Lights(0, false, true);
    }

    private static final Surface[] HULL = load("sol_hull");
    private static final Surface[] DISTANT_HULL = Arrays.stream(HULL).filter(surface -> {
        String group = surface.face.group();
        return !group.contains("heat_band") && !group.contains("latch") && !group.contains("stripe")
                && !group.contains("grille") && !group.endsWith("_rail") && !group.endsWith("_bezel")
                && !group.endsWith("_cheek_lid") && !group.endsWith("_fin_root")
                && surface.grade == 0 && surface.cell == 0;
    }).toArray(Surface[]::new);
    private static final Surface[] PULSE = load("module_pulse");
    private static final Surface[] TUBE = load("module_tube");
    private static final Surface[] TOOL = load("module_tool");

    private SolGliderModel() {}

    private static Surface[] load(String mesh) {
        var faces = FlatObjMesh.load("/assets/drmd/models/entity/sol/" + mesh + ".obj");
        var baked = new Surface[faces.length];
        for (int i = 0; i < faces.length; i++) {
            var face = faces[i];
            String material = face.material();
            int rgb = Integer.parseInt(material.substring(material.lastIndexOf('_') + 1), 16);
            String group = face.group();
            int grade = group.contains("_booster_") ? Integer.parseInt(group.substring(group.lastIndexOf('_') + 1)) : 0;
            int cell = group.startsWith("charge_") ? Integer.parseInt(group.substring("charge_".length())) : 0;
            Lamp lamp = Lamp.NONE;
            if (material.startsWith("lit_")) {
                if (cell != 0) lamp = Lamp.RESERVE;
                else if (grade != 0 || group.endsWith("_exhaust_ring")) lamp = Lamp.RING;
                else if (group.endsWith("_exhaust_core")) lamp = Lamp.CORE;
                else lamp = Lamp.FIXED;
            } else if (group.endsWith("_throat") && material.startsWith("coat_rust_")) {
                lamp = Lamp.THROAT;
            }
            baked[i] = new Surface(face, 0xff000000 | rgb, lamp, grade, cell);
        }
        return baked;
    }

    public static void draw(MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        draw(matrices, consumers, light, false, ItemStack.EMPTY);
    }

    static void draw(MatrixStack matrices, VertexConsumerProvider consumers, int light, boolean distant, ItemStack engine) {
        draw(matrices, consumers, light, distant, engine, Lights.PREVIEW);
    }

    static void draw(MatrixStack matrices, VertexConsumerProvider consumers, int light, boolean distant, ItemStack engine,
                     Lights lights) {
        int grade = engine.getItem() instanceof AcceleratorModuleItem module ? module.tier() : 0;
        emit(matrices, consumers, light, distant ? DISTANT_HULL : HULL, grade, lights);
    }

    public static void drawModule(MatrixStack matrices, VertexConsumerProvider consumers, int light,
                                  ShipWeaponSlot slot, ItemStack stack) {
        if (stack.isEmpty() || !DroneArsenal.supported(stack)) return;
        Surface[] module = TOOL;
        if (stack.getItem() instanceof DescentWeaponItem weapon) {
            var entry = ArsenalCatalog.get(weapon.getDef().id);
            module = entry == null ? PULSE : switch (entry.family()) {
                case ROCKET, MINE, ORDNANCE -> TUBE;
                case DRILL, BUILD -> TOOL;
                default -> PULSE;
            };
        } else if (stack.getItem() instanceof BombardmentItems.BombBayItem) {
            module = TUBE;
        }
        var mount = SolHardpoints.mount(slot);
        matrices.push();
        try {
            matrices.translate(mount.x, mount.y, mount.z);
            emit(matrices, consumers, light, module, 0, Lights.PREVIEW);
        } finally {
            matrices.pop();
        }
    }

    private static void emit(MatrixStack matrices, VertexConsumerProvider consumers, int light, Surface[] surfaces,
                             int grade, Lights lights) {
        var buffer = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(WHITE));
        var transform = matrices.peek();
        int ring = grade == 0 ? 0 : AfterburnerTiers.colorArgb(grade);
        for (Surface surface : surfaces) {
            if (surface.grade > grade) continue;
            var face = surface.face;
            int tint = surface.tint;
            int illumination = light;
            if (surface.lamp != Lamp.NONE) {
                illumination = LightmapTextureManager.MAX_LIGHT_COORDINATE;
                switch (surface.lamp) {
                    case RING -> {
                        if (ring != 0) tint = ring;
                        if (lights.parked) illumination = light;
                    }
                    case CORE -> {
                        if (lights.parked) {
                            tint = 0xff303c42;
                            illumination = light;
                        } else if (lights.boost) tint = 0xffffffff;
                    }
                    case THROAT -> {
                        if (lights.boost) tint = 0xffffd580;
                        else illumination = light;
                    }
                    case RESERVE -> {
                        if (surface.cell > lights.reserve) {
                            tint = 0xff21505b;
                            illumination = light;
                        }
                    }
                    default -> { }
                }
            }
            for (var vertex : face.vertices()) {
                var point = vertex.position();
                buffer.vertex(transform.getPositionMatrix(), point.x(), point.y(), point.z())
                        .color(tint).texture(.5f, .5f).overlay(OverlayTexture.DEFAULT_UV).light(illumination)
                        .normal(transform, face.nx(), face.ny(), face.nz());
            }
        }
    }
}
