package com.terminaldetector.drmd.world.portal.gun;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalShotFxTest {
    private static final Identifier WORLD = Identifier.of("minecraft", "overworld");
    private static final Vec3d START = new Vec3d(21_543_219.125, 510_005.12, -29_950_198.625);

    @Test void keepsFractionalContactAndBothColorsAcrossTheNetwork() {
        var data = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            for (var event : new PortalShotFx[] {
                    new PortalShotFx(WORLD, START, START.add(0, 0, 192), 1, false),
                    new PortalShotFx(WORLD, START, START.add(.12, 3, .01), 2, true),
                    new PortalShotFx(WORLD, START, START, 1, true)}) {
                PortalShotFx.CODEC.encode(data, event);
                assertEquals(event, PortalShotFx.CODEC.decode(data));
                assertEquals(0, data.readableBytes());
            }
        } finally {
            data.release();
        }
    }

    @Test void visibilityIncludesNearMiddleButDoesNotExtendTheLinePastTheEnds() {
        var ribbon = new PortalShotFx(WORLD, START, START.add(192, 0, 0), 2, false);
        assertTrue(ribbon.near(START.add(96, 0, 127)));
        assertFalse(ribbon.near(START.add(96, 0, 129)));
        assertFalse(ribbon.near(START.add(-129, 0, 0)));
        assertFalse(ribbon.near(START.add(321, 0, 0)));
        var contact = new PortalShotFx(WORLD, START, START, 1, true);
        assertTrue(contact.near(START));
        assertTrue(contact.near(START.add(0, 0, -128)));
        assertFalse(contact.near(START.add(0, 0, 129)));
    }
}
