package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Four major wrecks use existing debris identities and handoff paths. Each is
 * its own connected, salvageable grid, not a decoration on the parent floor.
 */
public enum CitadelFragment {
    CROWN(OrbitalBeltSector.BROKEN_SPINDLE,3,-.017),
    FOUNDRY(OrbitalBeltSector.SHEARED_GALLERY,3,-.021),
    STORE(OrbitalBeltSector.SHEARED_GALLERY,4,.018),
    ANTENNA(OrbitalBeltSector.RELAY_SHELTER,4,.016);

    static final CitadelFragment[] ALL=values();
    private static final int MESH_BASE=OrbitalBeltSector.values().length+OrbitalBeltSector.LASER_DOCK.maxMember();
    public static final int MODEL_COUNT=ALL.length;
    static final BodyBounds BOUNDS = new BodyBounds(new Vec3(-14,0,-14),new Vec3(15,31,15));
    final OrbitalBeltSector sector;
    final int member;
    final double phase;

    CitadelFragment(OrbitalBeltSector sector,int member,double phase) {
        this.sector=sector;
        this.member=member;
        this.phase=phase;
    }

    public static CitadelFragment find(OrbitalBeltSector sector,int member) {
        if (member!=3 && member!=4) return null;
        for(var fragment:ALL) if(fragment.member==member && fragment.sector==sector)return fragment;
        return null;
    }

    public int mesh() { return MESH_BASE+ordinal(); }

    List<BlockBodyEntity.Cell> cells() {
        var grid=new LinkedHashMap<BlockPos,BlockState>();
        switch(this) {
            case CROWN -> crown(grid);
            case STORE, FOUNDRY -> hall(grid,this==FOUNDRY);
            case ANTENNA -> relay(grid);
        }
        return grid.entrySet().stream().map(e->new BlockBodyEntity.Cell(e.getKey(),e.getValue())).toList();
    }

    private static void box(Map<BlockPos,BlockState> grid,Block material,
                            int x0,int y0,int z0,int x1,int y1,int z1) {
        var state=material.getDefaultState();
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)
            grid.put(new BlockPos(x,y,z),state);
    }

    private static void crown(Map<BlockPos,BlockState> grid) {
        for(int sign:new int[]{-1,1}) {
            box(grid,Blocks.IRON_BLOCK,3*sign,0,-3,3*sign,29,-3);
            box(grid,Blocks.PRISMARINE_BRICKS,3*sign,2,3,3*sign,24,3);
        }
        for(int y:new int[]{3,11,19,24}) {
            for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++) {
                int d=Math.max(Math.abs(x),Math.abs(z));
                if(d<3 || Math.abs(x)+Math.abs(z)>10)continue;
                grid.put(new BlockPos(x,y,z),(d==6?Blocks.DARK_PRISMARINE:Blocks.OXIDIZED_COPPER).getDefaultState());
            }
        }
        box(grid,Blocks.CYAN_STAINED_GLASS,-2,20,-3,2,23,-3);
        box(grid,Blocks.IRON_BLOCK,-3,29,-3,3,29,-3);
        grid.put(new BlockPos(0,30,-3),Blocks.SEA_LANTERN.getDefaultState());
    }

    private static void hall(Map<BlockPos,BlockState> grid,boolean workshop) {
        Block trim=workshop?Blocks.OXIDIZED_COPPER:Blocks.PRISMARINE_BRICKS;
        box(grid,Blocks.DARK_PRISMARINE,-13,0,-10,13,0,10);
        box(grid,trim,-13,1,-10,13,12,-10);
        box(grid,Blocks.CYAN_STAINED_GLASS,-10,6,-10,10,9,-10);
        // A diagonal tear exposes both floors from the fractured end.
        for(int x=-13;x<=13;x++){
            int end=5+x/4;
            box(grid,trim,x,13,-10,x,13,end);
            if(x%5==0) {
                box(grid,Blocks.IRON_BLOCK,x,1,end,x,13,end);
                grid.put(new BlockPos(x,11,end),Blocks.SEA_LANTERN.getDefaultState());
            }
        }
        box(grid,Blocks.IRON_BLOCK,-13,6,-9,13,6,-5);
        for(int x=-9;x<=9;x+=6) {
            if (workshop) {
                box(grid,Blocks.IRON_BLOCK,x-1,1,-4,x+1,2,0);
                box(grid,Blocks.OXIDIZED_COPPER,x,7,-2,x,13,-2);
                box(grid,Blocks.IRON_BLOCK,x-1,7,-3,x+1,7,-1);
            } else {
                box(grid,Blocks.PRISMARINE_BRICKS,x-1,1,5,x+1,4,8);
                box(grid,Blocks.IRON_BLOCK,x-1,3,5,x+1,3,8);
            }
        }
    }

    private static void relay(Map<BlockPos,BlockState> grid) {
        box(grid,Blocks.OXIDIZED_COPPER,-8,0,-5,8,0,5);
        for(int x:new int[]{-5,5}) {
            box(grid,Blocks.IRON_BLOCK,x,1,-2,x,20,-2);
            box(grid,Blocks.CYAN_STAINED_GLASS,x,1,-1,x,6,5);
        }
        box(grid,Blocks.DARK_PRISMARINE,-5,7,-3,5,7,5);
        for(int y:new int[]{10,15,20}) {
            int span=y/2;
            box(grid,Blocks.IRON_BLOCK,-span,y,-2,span,y,-2);
            for (int x=-span;x<=span;x+=2)
                box(grid,Blocks.OXIDIZED_COPPER,x,y,-1,x,y,3);
            grid.put(new BlockPos(-span,y,-2),Blocks.SEA_LANTERN.getDefaultState());
        }
    }
}
