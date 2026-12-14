package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Surviving dock grid of each historical station. The keel is always connected
 * to the original boarding pad. Separate debris already has its own belt IDs. */
final class CitadelRuin {
    static final BlockPos RELAY = new BlockPos(-4, 2, -6);
    private static final Vec3 GRAVITY = new Vec3(0,-2,0), ZERO = new Vec3(0,0,0);
    private final Map<BlockPos,BlockState> cells;

    static void complete(OrbitalBeltSector sector, Map<BlockPos,BlockState> cells) {
        var ruin = new CitadelRuin(cells);
        switch (sector) {
            case BROKEN_SPINDLE -> ruin.spindle();
            case SHEARED_GALLERY -> ruin.tornDocks();
            case RELAY_SHELTER -> ruin.relay();
            case LASER_DOCK -> throw new IllegalArgumentException("The active dock is not a ruin");
        }
    }

    static void relayGravity(BlockBodyEntity body) {
        var lever = body.getLocalBlock(RELAY);
        boolean live = lever.isOf(Blocks.LEVER) && lever.get(Properties.POWERED)
                && body.getLocalBlock(RELAY.down()).isOf(Blocks.GOLD_BLOCK)
                && body.getLocalBlock(new BlockPos(0,4,-3)).isOf(Blocks.SEA_LANTERN);
        var next = live ? GRAVITY : ZERO;
        if (!body.passengerGravity().equals(next)) body.setPassengerGravity(next);
    }

    static Box bounds(OrbitalBeltSector sector, AsteroidOrbitRecord.Pose pose) {
        var local = switch (sector) {
            case BROKEN_SPINDLE -> new BodyBounds(new Vec3(-7,0,-7),new Vec3(20,56,7));
            case SHEARED_GALLERY -> new BodyBounds(new Vec3(-25,0,-11),new Vec3(26,15,12));
            case RELAY_SHELTER -> new BodyBounds(new Vec3(-9,0,-12),new Vec3(10,24,6));
            case LASER_DOCK -> throw new IllegalArgumentException("The active dock is not a ruin");
        };
        var p = pose.centre();
        var hull = OrientedBox.local(local,new Vec3(p.x,p.y,p.z),ZERO,pose.rotation()).bounds();
        return new Box(hull.min().x(),hull.min().y(),hull.min().z(),hull.max().x(),hull.max().y(),hull.max().z()).expand(1.5);
    }

    private CitadelRuin(Map<BlockPos,BlockState> cells) { this.cells = cells; }

    private void put(int x,int y,int z,Block material) {
        cells.put(new BlockPos(x,y,z),material.getDefaultState());
    }

    private void slab(int x0,int x1,int y,int z0,int z1,Block material) {
        for (int x=x0;x<=x1;x++) for(int z=z0;z<=z1;z++) put(x,y,z,material);
    }

    private void strut(int x,int z,int y0,int y1) {
        for (int y=y0;y<=y1;y++) put(x,y,z,Blocks.IRON_BLOCK);
    }

    private void spindle() {
        // Cut-away shaft with an uninterrupted vertical 3x3 route.
        for(int s : new int[]{-1,1}) {
            strut(3*s,-3,0,s>0?55:50);
            strut(3*s,3,0,s>0?33:46);
        }
        for(int y=8;y<=48;y+=8) {
            int cut = y<=32 ? 5 : y==40 ? 2 : 0;
            for(int x=-5;x<=5;x++)for(int z=-5;z<=cut;z++){
                if(Math.abs(x)<=1 && Math.abs(z)<=1)continue;
                put(x,y,z,Math.abs(x)==5||z==-5 ? Blocks.DARK_PRISMARINE : Blocks.OXIDIZED_COPPER);
            }
            for(int s : new int[]{-1,1}) {
                put(4*s,y,-4,Blocks.SEA_LANTERN);
                slab(-4,4,y+1,-5,-5,Blocks.PRISMARINE_BRICKS);
            }
        }
        // A broken gallery forks after the second landing.
        for(int z=-3;z<=3;z++) slab(5,16-z,16,z,z,Blocks.PRISMARINE_BRICKS);
        for(int x=6;x<=13;x+=3) {
            strut(x,-3,17,21);
            strut(x,3,17,21);
            slab(x,x,21,-3,3,Blocks.IRON_BLOCK);
        }
        slab(5,13,21,-1,1,Blocks.CYAN_STAINED_GLASS);
    }

    private void tornDocks() {
        // Two open hangars. The upper bridge has been torn through. The lower
        // keel remains the sole link, so cutting it can release a whole hangar.
        slab(-25,25,0,-2,-2,Blocks.IRON_BLOCK);
        for(int s : new int[]{-1,1}) {
            int z0 = s>0 ? -11 : -5;
            int z1 = z0+16;
            for(int i=10;i<=25;i++) {
                int x=i*s;
                slab(x,x,0,z0,z1,Blocks.DARK_PRISMARINE);
                if(i>12)slab(x,x,7,z0,z1,Blocks.OXIDIZED_COPPER);
                if(i>14)slab(x,x,14,z0,z1-5,Blocks.PRISMARINE_BRICKS);
                for(int y=1;y<=13;y++) {
                    put(x,y,z0,y==4||y==10 ? Blocks.CYAN_STAINED_GLASS : Blocks.PRISMARINE_BRICKS);
                    if(i==25 && y<7)put(x,y,z1,Blocks.IRON_BLOCK);
                }
                if(i%4==1){
                    strut(x,z1-5,0,14);
                    put(x,8,z1-5,Blocks.SEA_LANTERN);
                }
            }
            for(int z=-3;z<=1;z++)for(int i=(s>0?6:2)+Math.abs(z);i<=13;i++)
                put(i*s,7,z,Blocks.IRON_BLOCK);
            for(int x=11;x<23;x+=4)put(x*s,0,z0+2,Blocks.SEA_LANTERN);
        }
    }

    private void relay() {
        slab(-9,9,0,-12,-1,Blocks.DARK_PRISMARINE);
        slab(-3,3,0,0,5,Blocks.OXIDIZED_COPPER);
        for(int y=1;y<=7;y++) {
            slab(-9,9,y,-12,-12,y==4?Blocks.CYAN_STAINED_GLASS:Blocks.PRISMARINE_BRICKS);
            for(int s : new int[]{-1,1}) {
                int x=s*9;
                if(y>=6||s<0)slab(x,x,y,-11,-1,Blocks.IRON_BLOCK);
                slab(Math.min(3*s,x),Math.max(3*s,x),y,-1,-1,Blocks.PRISMARINE_BRICKS);
            }
        }
        slab(-9,9,8,-12,-1,Blocks.OXIDIZED_COPPER);
        for(int x=-1;x<=1;x++)for(int z=-10;z<=-8;z++)cells.remove(new BlockPos(x,8,z));
        for(int x : new int[]{-7,7}) {
            strut(x,-8,9,21);
            slab(x-2,x+2,19,-8,-8,Blocks.OXIDIZED_COPPER);
            put(x,22,-8,Blocks.SEA_LANTERN);
        }
        for(int x=3;x<=7;x++) {
            slab(x,x,1,-10,-9,Blocks.PRISMARINE_BRICKS);
            put(x,2,-10,Blocks.CYAN_STAINED_GLASS);
        }
        cells.put(RELAY.down(),Blocks.GOLD_BLOCK.getDefaultState());
        cells.put(RELAY,Blocks.LEVER.getDefaultState().with(Properties.BLOCK_FACE,BlockFace.FLOOR)
                .with(Properties.HORIZONTAL_FACING,Direction.SOUTH).with(Properties.POWERED,true));
    }
}
