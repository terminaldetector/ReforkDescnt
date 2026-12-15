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
    private record Surface(FlatObjMesh.Face face, int tint, boolean emissive) {}
    private static final Surface[] HULL = load("sol_hull");
    private static final Surface[] DISTANT_HULL = Arrays.stream(HULL).filter(surface -> {
        String group = surface.face.group();
        return !group.contains("heat_band") && !group.contains("latch") && !group.contains("stripe")
                && !group.contains("grille") && !group.endsWith("_rail");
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
            baked[i] = new Surface(face, 0xff000000 | rgb, material.startsWith("lit_"));
        }
        return baked;
    }

    public static void draw(MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        draw(matrices, consumers, light, false, ItemStack.EMPTY);
    }

    static void draw(MatrixStack matrices, VertexConsumerProvider consumers, int light, boolean distant, ItemStack engine) {
        int ring = engine.getItem() instanceof AcceleratorModuleItem module ? AfterburnerTiers.colorArgb(module.tier()) : 0;
        emit(matrices, consumers, light, distant ? DISTANT_HULL : HULL, ring);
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
            emit(matrices, consumers, light, module, 0);
        } finally {
            matrices.pop();
        }
    }

    private static void emit(MatrixStack matrices, VertexConsumerProvider consumers, int light, Surface[] surfaces, int ring) {
        var buffer = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(WHITE));
        var transform = matrices.peek();
        for (Surface surface : surfaces) {
            var face = surface.face;
            int tint = ring != 0 && surface.emissive && face.group().endsWith("_exhaust_ring") ? ring : surface.tint;
            int illumination = surface.emissive ? LightmapTextureManager.MAX_LIGHT_COORDINATE : light;
            for (var vertex : face.vertices()) {
                var point = vertex.position();
                buffer.vertex(transform.getPositionMatrix(), point.x(), point.y(), point.z())
                        .color(tint).texture(.5f, .5f).overlay(OverlayTexture.DEFAULT_UV).light(illumination)
                        .normal(transform, face.nx(), face.ny(), face.nz());
            }
        }
    }
}
