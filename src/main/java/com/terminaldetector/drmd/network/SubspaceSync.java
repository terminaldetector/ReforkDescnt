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
    /** Unloaded or damaged landmarks are omitted. Both shortcut ends travel together. */
    public record Chart(BlockPos entry,BlockPos exit,BlockPos cache,BlockPos near,BlockPos far,boolean returnOpen,
                        int liveWalls,int scannedWalls) {
        public Chart(BlockPos entry,BlockPos exit,BlockPos cache,BlockPos near,BlockPos far,boolean returnOpen) {
            this(entry,exit,cache,near,far,returnOpen,0,0);
        }
        /** The pilot flies into the pocket, never into the reflective blocks. */
        public BlockPos alcove(){return liveWalls==0?null:exit.add(10,0,28);}

        public Chart {
            if (((liveWalls|scannedWalls)&~7)!=0 || entry==null || exit==null || entry.equals(exit) || (near==null)!=(far==null)
                    || near!=null && near.equals(far) || !local(exit,cache) || !local(exit,near) || !local(exit,far))
                throw new IllegalArgumentException("Invalid expedition landmarks");
        }
        private static boolean local(BlockPos origin,BlockPos marker) {
            return marker==null || com.terminaldetector.drmd.world.subspace.SubspaceLayout.contains(
                    (double)marker.getX()-origin.getX(),(double)marker.getY()-origin.getY(),(double)marker.getZ()-origin.getZ());
        }
    }

    // Three ints preserve the full vertical range of the cubic world.
    private static void write(RegistryByteBuf b,BlockPos pos) {
        b.writeInt(pos.getX());b.writeInt(pos.getY());b.writeInt(pos.getZ());
    }
    private static BlockPos read(RegistryByteBuf b) {return new BlockPos(b.readInt(),b.readInt(),b.readInt());}

    public record Snapshot(Identifier world,View view,BlockPos insideOrigin,int phase,Chart chart) implements CustomPayload {
        public Snapshot(Identifier world,View view,BlockPos insideOrigin,int phase) {
            this(world,view,insideOrigin,phase,null);
        }
        public Snapshot {
            if (!SubspacePhase.valid(phase) || insideOrigin==null && chart==null && phase!=0
                    || chart!=null && (!view.available || (insideOrigin==null
                        ? chart.liveWalls!=0 || chart.scannedWalls!=0 || !chart.returnOpen || chart.cache!=null || chart.near!=null
                        : !chart.exit.equals(insideOrigin))))
                throw new IllegalArgumentException("Invalid expedition sky or chart");
        }
        public static final Id<Snapshot> ID=new Id<>(Identifier.of("drmd","subspace_route_v5"));
        public static final PacketCodec<RegistryByteBuf,Snapshot> CODEC=PacketCodec.of((s,b)->{
            b.writeIdentifier(s.world);
            View v=s.view;
            b.writeByte((v.available?1:0)|(v.entered?2:0)|(v.energy?4:0)|(v.defeated?8:0)|(v.claimed?16:0)|
                    (v.returned?32:0)|(s.insideOrigin!=null?64:0)|(s.chart!=null?128:0));
            b.writeByte(v.objective);
            if (s.insideOrigin!=null || s.chart!=null) {
                write(b,s.insideOrigin!=null?s.insideOrigin:s.chart.exit);
                b.writeByte(s.phase);
            }
            if(v.available) write(b,v.target);
            if(s.chart!=null) {
                var c=s.chart;
                write(b,c.entry);
                b.writeByte((c.returnOpen?1:0)|(c.cache!=null?2:0)|(c.near!=null?4:0));
                b.writeByte(c.liveWalls | c.scannedWalls<<3);
                if (c.cache!=null) write(b,c.cache);
                if (c.near!=null) {write(b,c.near);write(b,c.far);}
            }
        },b->{
            Identifier world=b.readIdentifier();
            int mask=b.readUnsignedByte(),goal=b.readUnsignedByte();
            if(((mask&64)!=0&&(mask&3)!=3)||goal>7||((mask&1)==0)!=(goal==0)) throw new IllegalArgumentException("Invalid expedition");
            BlockPos origin=(mask&192)==0?null:read(b);
            int phase=origin==null?0:b.readUnsignedByte();
            BlockPos pos=goal==0?null:read(b);
            Chart chart=null;
            if ((mask&128)!=0) {
                var entry=read(b);
                int flags=b.readUnsignedByte();
                if (flags>7) throw new IllegalArgumentException("Invalid chart flags");
                int walls=b.readUnsignedByte();
                chart=new Chart(entry,origin,(flags&2)!=0?read(b):null,(flags&4)!=0?read(b):null,
                        (flags&4)!=0?read(b):null,(flags&1)!=0,walls&7,walls>>>3);
            }
            return new Snapshot(world,new View((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0,
                    (mask&16)!=0,(mask&32)!=0,pos,goal),(mask&64)!=0?origin:null,phase,chart);
        });
        @Override public Id<? extends CustomPayload> getId(){return ID;}
    }

    public static void register(){PayloadTypeRegistry.playS2C().register(Snapshot.ID,Snapshot.CODEC);}
    public static void send(ServerPlayerEntity player,View view,BlockPos insideOrigin,Chart chart){
        var payload=new Snapshot(player.getWorld().getRegistryKey().getValue(),view,insideOrigin,insideOrigin==null&&chart==null?0:SubspacePhase.get(player),chart);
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
    public static Chart chart(Identifier world,double x,double y,double z) {
        var data=client;
        return data!=null && originAt(world,x,y,z)!=null ? data.chart : null;
    }

    /** The approach camera slides up to one block past the south-facing destination.
     * A preview must never put the pilot into the local physics or map scope. */
    public static BlockPos previewOrigin(Identifier world,BlockPos source,double x,double y,double z) {
        var data=client;
        if (source==null || data==null || !data.world.equals(world) || data.chart==null) return null;
        var c=data.chart;
        double slide=z-c.exit.getZ()-1;
        return c.returnOpen && source.equals(c.entry) && Math.abs(x-c.exit.getX()-.5)<1e-5
                && Math.abs(y-c.exit.getY()-.5)<1e-5 && slide>=-1e-5 && slide<=1.00001 ? c.exit : null;
    }

    public static boolean hasSky(Identifier world) {
        var data=client;
        return data!=null && data.world.equals(world) && (data.insideOrigin!=null || data.chart!=null);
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
