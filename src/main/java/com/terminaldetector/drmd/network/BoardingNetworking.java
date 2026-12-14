package com.terminaldetector.drmd.network;

import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.forge.networking.v1.*;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public final class BoardingNetworking {
    public static final int PROTOCOL=7;
    /** One independent bearing and one imminent step across a seam. */
    public static final int MAX_OTHER_DECKS=2;
    public static final int MAX_FIXED_MEMBERS=128;
    public static final int PREDICTION_HISTORY=32;
    private BoardingNetworking() {}
    public record Ready(int version) implements CustomPayload {
        public static final Id<Ready> ID=new Id<>(Identifier.of("drmd","boarding_ready"));
        public static final PacketCodec<RegistryByteBuf,Ready> CODEC=PacketCodec.of((p,b)->b.writeVarInt(p.version),b->new Ready(b.readVarInt()));
        public Id<? extends CustomPayload> getId(){return ID;}
    }
    public record Input(int epoch,int sequence,float strafe,float forward,boolean jump,float lookX,float lookY,float lookZ) implements CustomPayload {
        public static final Id<Input> ID=new Id<>(Identifier.of("drmd","boarding_input"));
        public static final PacketCodec<RegistryByteBuf,Input> CODEC=PacketCodec.of((p,b)->{
            b.writeVarInt(p.epoch);b.writeVarInt(p.sequence);b.writeFloat(p.strafe);b.writeFloat(p.forward);b.writeBoolean(p.jump);
            b.writeFloat(p.lookX);b.writeFloat(p.lookY);b.writeFloat(p.lookZ);
        },b->new Input(b.readVarInt(),b.readVarInt(),b.readFloat(),b.readFloat(),b.readBoolean(),b.readFloat(),b.readFloat(),b.readFloat()));
        public Id<? extends CustomPayload> getId(){return ID;}
    }
    /** Material identity and actual relative pose in one active FIXED component; never an articulated child. */
    public record FixedBody(int id,java.util.UUID uuid,long shapeRevision,long portalEpoch,double x,double y,double z,double qx,double qy,double qz,double qw) {
        public FixedBody {
            java.util.Objects.requireNonNull(uuid);double norm=qx*qx+qy*qy+qz*qz+qw*qw;
            if(id<0||shapeRevision<0||portalEpoch<0||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)
                ||Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))>65536||!Double.isFinite(norm)||Math.abs(norm-1)>1e-6)throw new IllegalArgumentException("invalid fixed-island pose");
        }
        private void write(RegistryByteBuf b){b.writeVarInt(id);b.writeUuid(uuid);b.writeVarLong(shapeRevision);b.writeVarLong(portalEpoch);b.writeDouble(x);b.writeDouble(y);b.writeDouble(z);b.writeDouble(qx);b.writeDouble(qy);b.writeDouble(qz);b.writeDouble(qw);}
        private static FixedBody read(RegistryByteBuf b){return new FixedBody(b.readVarInt(),b.readUuid(),b.readVarLong(),b.readVarLong(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble());}
    }
    public record BodyState(double x,double y,double z,double qx,double qy,double qz,double qw,
                            double vx,double vy,double vz,double lx,double ly,double lz,double gx,double gy,double gz,boolean paused,long shapeRevision,java.util.List<FixedBody> fixed) {
        public BodyState {
            if(fixed==null)paused=true;else{
                if(fixed.size()>MAX_FIXED_MEMBERS)throw new IllegalArgumentException("fixed-island bound");fixed=java.util.List.copyOf(fixed);
                var ids=new java.util.HashSet<Integer>();var uuids=new java.util.HashSet<java.util.UUID>();for(var body:fixed)if(!ids.add(body.id)||!uuids.add(body.uuid))throw new IllegalArgumentException("duplicate fixed-island identity");
            }
        }
        public BodyState(double x,double y,double z,double qx,double qy,double qz,double qw,double vx,double vy,double vz,double lx,double ly,double lz,double gx,double gy,double gz,boolean paused,long shapeRevision){this(x,y,z,qx,qy,qz,qw,vx,vy,vz,lx,ly,lz,gx,gy,gz,paused,shapeRevision,java.util.List.of());}
        public boolean contains(int id) {
            if (fixed!=null) for (var member:fixed) if (member.id()==id) return true;
            return false;
        }
        private void write(RegistryByteBuf b) {
            b.writeDouble(x);b.writeDouble(y);b.writeDouble(z);b.writeDouble(qx);b.writeDouble(qy);b.writeDouble(qz);b.writeDouble(qw);
            b.writeDouble(vx);b.writeDouble(vy);b.writeDouble(vz);b.writeDouble(lx);b.writeDouble(ly);b.writeDouble(lz);b.writeDouble(gx);b.writeDouble(gy);b.writeDouble(gz);b.writeBoolean(paused);b.writeVarLong(shapeRevision);
            b.writeBoolean(fixed!=null);if(fixed!=null){b.writeVarInt(fixed.size());for(var member:fixed)member.write(b);}
        }
        private static BodyState read(RegistryByteBuf b) {
            double x=b.readDouble(),y=b.readDouble(),z=b.readDouble(),qx=b.readDouble(),qy=b.readDouble(),qz=b.readDouble(),qw=b.readDouble();
            double vx=b.readDouble(),vy=b.readDouble(),vz=b.readDouble(),lx=b.readDouble(),ly=b.readDouble(),lz=b.readDouble(),gx=b.readDouble(),gy=b.readDouble(),gz=b.readDouble();boolean paused=b.readBoolean();long revision=b.readVarLong();
            java.util.List<FixedBody> members=null;if(b.readBoolean()){int count=b.readVarInt();if(count<0||count>MAX_FIXED_MEMBERS)throw new IllegalArgumentException("fixed-island packet bound");members=new java.util.ArrayList<>(count);for(int i=0;i<count;i++)members.add(FixedBody.read(b));}
            return new BodyState(x,y,z,qx,qy,qz,qw,vx,vy,vz,lx,ly,lz,gx,gy,gz,paused,revision,members);
        }
    }
    public record PassengerPose(double x,double y,double z,double w,int gravityOwner) {
        public static final PassengerPose WORLD=new PassengerPose(0,0,0,1,-1);
        public com.terminaldetector.drmd.client.portal.PortalTransform.Quat frame(){return new com.terminaldetector.drmd.client.portal.PortalTransform.Quat(x,y,z,w).normalized();}
    }
    /** Each extra support is a physical body with its own velocity and inertia.
     * It is not a rigid child of the gravity source. */
    public record Deck(int id, BodyState motion) {
        public Deck {
            if (id<0 || motion==null || (motion.fixed()!=null && !motion.contains(id)))
                throw new IllegalArgumentException("missing deck anchor");
        }
        private static void write(RegistryByteBuf b,java.util.List<Deck> decks) {
            b.writeVarInt(decks.size());
            for (var deck:decks) { b.writeVarInt(deck.id()); deck.motion().write(b); }
        }
        private static java.util.List<Deck> read(RegistryByteBuf b) {
            int count=b.readVarInt();
            if (count<0 || count>MAX_OTHER_DECKS) throw new IllegalArgumentException("boarding deck limit");
            if (count==0) return java.util.List.of();
            var result=new java.util.ArrayList<Deck>(count);
            for (int i=0;i<count;i++) result.add(new Deck(b.readVarInt(),BodyState.read(b)));
            return result;
        }
    }
    public record State(int epoch,int acknowledgment,boolean active,int support,double x,double y,double z,double vx,double vy,double vz,boolean grounded,PassengerPose pose,BodyState body,Identifier dimension,java.util.List<Deck> decks) implements CustomPayload {
        public State(int epoch,int acknowledgment,boolean active,int support,double x,double y,double z,double vx,double vy,double vz,
                     boolean grounded,PassengerPose pose,BodyState body,Identifier dimension) {
            this(epoch,acknowledgment,active,support,x,y,z,vx,vy,vz,grounded,pose,body,dimension,java.util.List.of());
        }
        public State {
            if (decks.size()>MAX_OTHER_DECKS) throw new IllegalArgumentException("boarding deck limit");
            decks=java.util.List.copyOf(decks);
            if (!decks.isEmpty()) {
                if (!active || body==null) throw new IllegalArgumentException("extra deck without primary");
                var ids=new java.util.HashSet<Integer>();
                var uuids=new java.util.HashSet<java.util.UUID>();
                addIdentity(ids,uuids,pose.gravityOwner()>=0?pose.gravityOwner():support,body);
                for (var deck:decks) addIdentity(ids,uuids,deck.id(),deck.motion());
            }
        }
        private static void addIdentity(java.util.Set<Integer> ids,java.util.Set<java.util.UUID> uuids,int root,BodyState body) {
            if (body.fixed()==null || body.fixed().isEmpty()) {
                if (!ids.add(root)) throw new IllegalArgumentException("reused boarding root");
            } else for (var member:body.fixed()) {
                if (!ids.add(member.id()) || !uuids.add(member.uuid()))
                    throw new IllegalArgumentException("body occurs in more than one deck");
            }
        }
        public int primaryId(){return pose.gravityOwner()>=0?pose.gravityOwner():support;}

        public static final Id<State> ID=new Id<>(Identifier.of("drmd","boarding_state"));
        public static final PacketCodec<RegistryByteBuf,State> CODEC=PacketCodec.of((p,b)->{
            b.writeVarInt(p.epoch);b.writeVarInt(p.acknowledgment);b.writeBoolean(p.active);b.writeVarInt(p.support);
            b.writeDouble(p.x);b.writeDouble(p.y);b.writeDouble(p.z);b.writeDouble(p.vx);b.writeDouble(p.vy);b.writeDouble(p.vz);b.writeBoolean(p.grounded);
            b.writeDouble(p.pose.x);b.writeDouble(p.pose.y);b.writeDouble(p.pose.z);b.writeDouble(p.pose.w);b.writeVarInt(p.pose.gravityOwner);
            b.writeBoolean(p.body!=null);if(p.body!=null)p.body.write(b);
            b.writeIdentifier(p.dimension);Deck.write(b,p.decks());
        },b->new State(b.readVarInt(),b.readVarInt(),b.readBoolean(),b.readVarInt(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readBoolean(),new PassengerPose(b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),b.readVarInt()),b.readBoolean()?BodyState.read(b):null,b.readIdentifier(),Deck.read(b)));
        public Id<? extends CustomPayload> getId(){return ID;}
    }
    public static void register() {
        PayloadTypeRegistry.playC2S().register(Ready.ID,Ready.CODEC);
        PayloadTypeRegistry.playC2S().register(Input.ID,Input.CODEC);
        PayloadTypeRegistry.playS2C().register(State.ID,State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Input.ID,(p,c)->c.server().execute(()->BoardingSystem.receive(c.player(),p)));
        ServerPlayNetworking.registerGlobalReceiver(Ready.ID,(p,c)->c.server().execute(()->BoardingSystem.ready(c.player(),p.version)));
    }
}
