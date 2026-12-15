package com.terminaldetector.drmd.world.portal.gun;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

/** One short-lived visual per visible section of a portal projection. */
public record PortalShotFx(Identifier dimension, Vec3d from, Vec3d to, int slot, boolean impact) implements CustomPayload {
    public static final Id<PortalShotFx> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "portal_shot_fx"));
    public static final PacketCodec<RegistryByteBuf, PortalShotFx> CODEC = PacketCodec.of((fx, buf) -> {
        buf.writeIdentifier(fx.dimension);
        // Preserve the sub-block contact offset even at the edge of a large world.
        buf.writeVec3d(fx.from);
        buf.writeVec3d(fx.to);
        buf.writeByte(fx.slot);
        buf.writeBoolean(fx.impact);
    }, buf -> new PortalShotFx(buf.readIdentifier(), buf.readVec3d(), buf.readVec3d(),
            buf.readUnsignedByte(), buf.readBoolean()));

    @Override public Id<? extends CustomPayload> getId() { return ID; }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(ID, CODEC);
    }

    public static void segment(ServerWorld world, Vec3d from, Vec3d to, int slot, boolean impact) {
        if (slot < 1 || slot > 2 || !Double.isFinite(from.squaredDistanceTo(to)) || !impact && from.equals(to)) return;
        var fx = new PortalShotFx(world.getRegistryKey().getValue(), from, to, slot, impact);
        for (var player : world.getPlayers()) {
            if (fx.near(player.getPos())) ServerPlayNetworking.send(player, fx);
        }
    }

    // Include observers near the middle as well as both ends. A remote contact has no trail.
    boolean near(Vec3d eye) {
        var delta = to.subtract(from);
        double lengthSq = delta.lengthSquared();
        double t = lengthSq == 0 ? 0 : Math.clamp(eye.subtract(from).dotProduct(delta) / lengthSq, 0, 1);
        return eye.squaredDistanceTo(from.add(delta.multiply(t))) <= 128 * 128;
    }
}
