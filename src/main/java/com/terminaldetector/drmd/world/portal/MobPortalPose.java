package com.terminaldetector.drmd.world.portal;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.PlayerLookup;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.network.packet.s2c.play.EntityPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.util.Identifier;
import java.util.UUID;

/** The native position and velocity packets own the destination. Only the visual turn is extra. */
public record MobPortalPose(Identifier dimension, int id, UUID uuid, float headYaw,
                            float x, float y, float z, float w) implements CustomPayload {
    public static final Id<MobPortalPose> ID = new Id<>(Identifier.of(DescentMod.MOD_ID, "mob_portal_pose"));
    public static final PacketCodec<RegistryByteBuf, MobPortalPose> CODEC = PacketCodec.of((pose, buf) -> {
        buf.writeIdentifier(pose.dimension);
        buf.writeVarInt(pose.id);
        buf.writeUuid(pose.uuid);
        buf.writeFloat(pose.headYaw);
        buf.writeFloat(pose.x);
        buf.writeFloat(pose.y);
        buf.writeFloat(pose.z);
        buf.writeFloat(pose.w);
    }, buf -> new MobPortalPose(buf.readIdentifier(), buf.readVarInt(), buf.readUuid(), buf.readFloat(),
            buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));

    @Override public Id<? extends CustomPayload> getId() { return ID; }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(ID, CODEC);
    }

    static void publish(MobEntity mob, Quat turn) {
        var pose = new MobPortalPose(mob.getWorld().getRegistryKey().getValue(), mob.getId(), mob.getUuid(),
                mob.getHeadYaw(), (float)turn.x(), (float)turn.y(), (float)turn.z(), (float)turn.w());
        var position = new EntityPositionS2CPacket(mob);
        var velocity = new EntityVelocityUpdateS2CPacket(mob);
        for (var viewer : PlayerLookup.tracking(mob)) {
            if (viewer.networkHandler == null || viewer.isRemoved() || viewer.getWorld() != mob.getWorld()
                    || !ServerPlayNetworking.canSend(viewer, ID)) continue;
            viewer.networkHandler.sendPacket(position);
            viewer.networkHandler.sendPacket(velocity);
            ServerPlayNetworking.send(viewer, pose);
        }
    }
}
