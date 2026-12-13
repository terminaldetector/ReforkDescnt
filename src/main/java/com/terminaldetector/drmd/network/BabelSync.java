package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.Map;
import java.util.WeakHashMap;

/** Recipient-specific display data only. Reading a journal never creates progress. */
public final class BabelSync {
    private BabelSync(){}
    public record View(boolean available,boolean seen,boolean informed,boolean repaired,boolean powered,
                       boolean claimed,long revision,BlockPos target,int objective){}
    public static final View NONE=new View(false,false,false,false,false,false,0,null,0);
    private static final Map<ServerPlayerEntity,Snapshot> SENT=new WeakHashMap<>();
    private static volatile Snapshot client;

    public record Snapshot(Identifier world,View view) implements CustomPayload {
        public static final Id<Snapshot> ID=new Id<>(Identifier.of("drmd","babel_journal"));
        public static final PacketCodec<RegistryByteBuf,Snapshot> CODEC=PacketCodec.of((s,b)->{
            b.writeIdentifier(s.world);
            var v=s.view;
            b.writeByte((v.available?1:0)|(v.seen?2:0)|(v.informed?4:0)|(v.repaired?8:0)
                |(v.powered?16:0)|(v.claimed?32:0)|(v.target!=null?64:0));
            b.writeVarLong(v.revision);
            b.writeByte(v.objective);
            // HUGE and stock profiles use different packed BlockPos layouts.
            if(v.target!=null){b.writeInt(v.target.getX());b.writeInt(v.target.getY());b.writeInt(v.target.getZ());}
        },b->{
            var world=b.readIdentifier();
            int mask=b.readUnsignedByte();
            long revision=b.readVarLong();
            int objective=b.readUnsignedByte();
            if(mask>127||objective>7||revision<0)throw new IllegalArgumentException("Invalid Babel journal snapshot");
            var target=(mask&64)==0?null:new BlockPos(b.readInt(),b.readInt(),b.readInt());
            return new Snapshot(world,new View((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0,
                (mask&16)!=0,(mask&32)!=0,revision,target,objective));
        });
        @Override public Id<? extends CustomPayload> getId(){return ID;}
    }

    public static void register(){PayloadTypeRegistry.playS2C().register(Snapshot.ID,Snapshot.CODEC);}
    public static void send(ServerPlayerEntity player,View view){
        var payload=new Snapshot(player.getWorld().getRegistryKey().getValue(),view);
        if(payload.equals(SENT.get(player))||!ServerPlayNetworking.canSend(player,Snapshot.ID))return;
        ServerPlayNetworking.send(player,payload);
        SENT.put(player,payload);
    }
    public static void receive(Snapshot snapshot){client=snapshot;}
    public static View current(Identifier world){
        var data=client;
        return data!=null && data.world.equals(world)?data.view:NONE;
    }
}
