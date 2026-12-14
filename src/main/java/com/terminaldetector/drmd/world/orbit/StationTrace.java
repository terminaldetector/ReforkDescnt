package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltStationFrame;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A render receipt for an existing physical section. Never drives a spawn or a joint. */
public record StationTrace(UUID id,int member,BeltStationFrame frame,int occupied) {
    public static final int ENGINEERING=-1;
    private static final int FIRST_RUIN=CitadelMount.FIRST+4;
    private static final OrbitalBeltSector[] RUINS = {OrbitalBeltSector.BROKEN_SPINDLE,
            OrbitalBeltSector.SHEARED_GALLERY,OrbitalBeltSector.RELAY_SHELTER};
    private static final int FIRST_FRAGMENT=FIRST_RUIN+RUINS.length;
    public static final int LIMIT=2+OrbitalStationPage.COUNT+4+RUINS.length+CitadelFragment.MODEL_COUNT;

    static int ruinMember(OrbitalBeltSector sector,int member) {
        var fragment=CitadelFragment.find(sector,member);
        if (fragment!=null)return FIRST_FRAGMENT+fragment.ordinal();
        for (int i=0;i<RUINS.length;i++) if (RUINS[i]==sector) return FIRST_RUIN+i;
        throw new IllegalArgumentException("Not a derelict sector");
    }
    private static boolean ruin(int member) {
        return member>=FIRST_RUIN && member<FIRST_FRAGMENT+CitadelFragment.MODEL_COUNT;
    }
    /** Reuse the analytic dock mesh slot when authority passes to a derelict grid. */
    public int ruinMesh() {
        if (member>=FIRST_FRAGMENT)return CitadelFragment.ALL[member-FIRST_FRAGMENT].mesh();
        return ruin(member)?RUINS[member-FIRST_RUIN].ordinal():-1;
    }

    public StationTrace {
        Objects.requireNonNull(id);
        Objects.requireNonNull(frame);
        if(!ruin(member) && member!=ENGINEERING && member!=0 && !OrbitalStationPage.isPage(member) && !OrbitalBeltSector.isWing(member))
            throw new IllegalArgumentException("Invalid station section");
    }

    public List<BlockBodyEntity.Cell> design() {
        if(member>=FIRST_FRAGMENT)return CitadelFragment.ALL[member-FIRST_FRAGMENT].cells();
        if(ruin(member))return RUINS[member-FIRST_RUIN].boardingModule();
        return switch(member){
            case ENGINEERING -> OrbitalStationEngineering.cells();
            case 0 -> OrbitalBeltSector.LASER_DOCK.boardingModule();
            default -> OrbitalBeltSector.LASER_DOCK.orbitalGeometry(member);
        };
    }

    // Three blocks per longitudinal slice on a wing, two vertically on the central shaft.
    // Recompute only after an edit. The physical grid remains the sole collision geometry.
    static int slices(BlockPos pos,boolean wing){
        int index=wing?pos.getX()/3:pos.getY()/2;
        return 1<<Math.clamp(index,0,31);
    }

    static final class Hull {
        int occupied=-1;
        private long revision=Long.MIN_VALUE;
        private int entity=-1;
        boolean update(BlockBodyEntity body,boolean wing){
            if(body.shapeRevision()==revision && body.getId()==entity)return false;
            int next=0;
            for(var cell:body.cells())next|=slices(cell.pos(),wing);
            revision=body.shapeRevision();
            entity=body.getId();
            boolean changed=next!=occupied;
            occupied=next;
            return changed;
        }
    }

    static BeltStationFrame sample(BlockBodyEntity body,long tick){
        return new BeltStationFrame(body.boardingMotionPaused()?Long.MIN_VALUE:tick,
                OrbitalStationState.physicalFrame(body, BlockPos.ORIGIN));
    }

    static BeltStationFrame freeze(BeltStationFrame frame){
        return frame==null || frame.worldTick()==Long.MIN_VALUE ? frame : new BeltStationFrame(Long.MIN_VALUE,frame.pose());
    }

    // On reload a real unloaded grid is stationary. The analytic orbit cannot take it back.
    static void write(NbtCompound outer,String key,BeltStationFrame frame){
        if(frame==null)return;
        var tag=new NbtCompound();
        var p=frame.pose();
        var q=p.rotation();
        tag.putDouble("x",p.centre().x);tag.putDouble("y",p.centre().y);tag.putDouble("z",p.centre().z);
        tag.putDouble("qx",q.x());tag.putDouble("qy",q.y());tag.putDouble("qz",q.z());tag.putDouble("qw",q.w());
        outer.put(key,tag);
    }

    static BeltStationFrame read(NbtCompound outer,String key){
        var tag=outer.getCompound(key);
        for(String name:List.of("x","y","z","qx","qy","qz","qw"))
            if(!tag.contains(name,net.minecraft.nbt.NbtElement.DOUBLE_TYPE))return null;
        var at=new Vec3d(tag.getDouble("x"),tag.getDouble("y"),tag.getDouble("z"));
        var q=new Quat(tag.getDouble("qx"),tag.getDouble("qy"),tag.getDouble("qz"),tag.getDouble("qw"));
        try{return new BeltStationFrame(Long.MIN_VALUE,new AsteroidOrbitRecord.Pose(at,q,Vec3d.ZERO,Vec3d.ZERO));}
        catch(IllegalArgumentException invalid){return null;}
    }
}
