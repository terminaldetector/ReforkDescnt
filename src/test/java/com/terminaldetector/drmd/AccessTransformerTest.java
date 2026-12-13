package com.terminaldetector.drmd;

import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.VehicleEntity;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Both overrides must work without any optional mod widening the game for us. */
class AccessTransformerTest {
    @Test void shippedDirectivesUseForgeRuntimeNames() throws IOException {
        try (var in = getClass().getResourceAsStream("/META-INF/accesstransformer.cfg")) {
            assertNotNull(in);
            var actual = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(line -> line.split("#", 2)[0].trim()).filter(line -> !line.isEmpty()).sorted().toList();
            assertEquals(List.of(
                    "public net.minecraft.world.entity.vehicle.VehicleEntity getDropItem()Lnet/minecraft/world/item/Item;",
                    "public-f net.minecraft.world.entity.Entity getBoundingBox()Lnet/minecraft/world/phys/AABB;"
            ), actual);
        }
    }

    @Test void boundingBoxCanBeOverridden() throws ReflectiveOperationException {
        var method = Entity.class.getDeclaredMethod("getBoundingBox");
        assertTrue(Modifier.isPublic(method.getModifiers()));
        assertFalse(Modifier.isFinal(method.getModifiers()));
    }

    @Test void vehicleDropIsAccessible() throws ReflectiveOperationException {
        assertTrue(Modifier.isPublic(VehicleEntity.class.getDeclaredMethod("asItem").getModifiers()));
    }
}
