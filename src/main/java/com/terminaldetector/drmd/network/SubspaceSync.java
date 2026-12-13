package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.world.subspace.SubspacePhase;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import java.util.Map;
import java.util.WeakHashMap;

/** The client receives the current destination, never an authority to advance a stage. */
public final class SubspaceSync {
    private SubspaceSync() {}
    public record View(boolean available, boolean entered, boolean energy, boolean defeated, boolean claimed,
                       boolean returned, BlockPos target, int objective) {}
    public static final View NONE = new View(false,false,false,false,false,false,null,0);
    private static final Map<ServerPlayerEntity,Snapshot> SENT = new WeakHashMap<>();
    private static volatile Snapshot client;
    public record Snapshot(Identifier world,View view,BlockPos insideOrigin,int phase) implements CustomPayload {
        public Snapshot {
            if (!SubspacePhase.valid(phase) || (insideOrigin == null && phase != 0))
                throw new IllegalArgumentException("Invalid expedition sky phase");
        }
        public static final Id<Snapshot> ID=new Id<>(Identifier.of("drmd","subspace_route_v3"));
        public static final PacketCodec<RegistryByteBuf,Snapshot> CODEC=PacketCodec.of((s,b)->{
            b.writeIdentifier(s.world);
            View v=s.view;
            b.writeByte((v.available?1:0)|(v.entered?2:0)|(v.energy?4:0)|(v.defeated?8:0)|
                    (v.claimed?16:0)|(v.returned?32:0)|(s.insideOrigin!=null?64:0));
            b.writeByte(v.objective);
            if(s.insideOrigin!=null) {
                b.writeInt(s.insideOrigin.getX());
                b.writeInt(s.insideOrigin.getY());
                b.writeInt(s.insideOrigin.getZ());
                b.writeByte(s.phase);
            }
            if(v.available) {
                b.writeInt(v.target.getX());
                b.writeInt(v.target.getY());
                b.writeInt(v.target.getZ());
            }
        },b->{
            Identifier world=b.readIdentifier();
            int mask=b.readUnsignedByte(),goal=b.readUnsignedByte();
            if(mask>127||((mask&64)!=0&&(mask&3)!=3)||goal>7||((mask&1)==0)!=(goal==0)) throw new IllegalArgumentException("Invalid expedition");
            BlockPos origin=(mask&64)==0?null:new BlockPos(b.readInt(),b.readInt(),b.readInt());
            int phase=origin==null?0:b.readUnsignedByte();
            BlockPos pos=goal==0?null:new BlockPos(b.readInt(),b.readInt(),b.readInt());
            return new Snapshot(world,new View((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0,
                    (mask&16)!=0,(mask&32)!=0,pos,goal),origin,phase);
        });
        @Override public Id<? extends CustomPayload> getId(){return ID;}
    }

    public static void register(){PayloadTypeRegistry.playS2C().register(Snapshot.ID,Snapshot.CODEC);}
    public static void send(ServerPlayerEntity player,View view,BlockPos insideOrigin){
        var payload=new Snapshot(player.getWorld().getRegistryKey().getValue(),view,insideOrigin,insideOrigin==null?0:SubspacePhase.get(player));
        if(payload.equals(SENT.get(player))||!ServerPlayNetworking.canSend(player,Snapshot.ID))return;
        ServerPlayNetworking.send(player,payload);
        SENT.put(player,payload);
    }
    public static void receive(Snapshot snapshot){client=snapshot;}
    /** No lookup or chunk scan per frame. A remote camera and a stale mission flag are insufficient. */
    public static boolean inside(Identifier world,double x,double y,double z){
        return originAt(world,x,y,z)!=null;
    }
    public static BlockPos originAt(Identifier world,double x,double y,double z){
        var data=client;
        if(data==null || !data.world.equals(world) || data.insideOrigin==null)return null;
        var o=data.insideOrigin;
        return com.terminaldetector.drmd.world.subspace.SubspaceLayout.contains(x-o.getX(),y-o.getY(),z-o.getZ())?o:null;
    }
    /** Use after originAt has confirmed the camera is in this expedition's volume. */
    public static int phase(Identifier world) {
        var data=client;
        return data!=null && data.world.equals(world) ? data.phase : 0;
    }
    public static View current(Identifier world){
        var data=client;
        return data!=null && data.world.equals(world)?data.view:NONE;
    }
}
