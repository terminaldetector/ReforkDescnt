package com.terminaldetector.drmd.world.contraption.mech;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity.Cell;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.List;

/** Authored quarter-cell panels. The mask is the material itself: the preview, the
 * visible grid, the collision proxy and any detached piece read the same occupancy. */
final class MechPlating {
    private MechPlating() {}

    // X points outboard on both sides. Z=0 is the leading edge. Every panel
    // keeps an actual contact patch with its supporting spar or armour cell.
    enum Form {
        CHINE((x,y,z) -> x+y<6 && x+z>0 && y+z>0 && y-z<3),
        BOOT((x,y,z) -> y<=z && (x<3 || z>0)),
        COWL((x,y,z) -> y<=z+1 && x+y<=5 && x-z<3),
        RIB((x,y,z) -> z>=2 || (y%2==0 && z>=1 && x<3)),
        VANES((x,y,z) -> z>=2 || x==0 || x==3 || y==0),
        FIN((x,y,z) -> x>=1 && x<=2 && y<=z+1),
        CAP((x,y,z) -> x+y<=4 && y-z<=1 && x+z<6),
        VISOR((x,y,z) -> y>=2 && (y==3 || z>0) && x+z>0),
        SPAR((x,y,z) -> (y==1 || y==2) && (z==1 || z==2)),
        STRUT((x,y,z) -> (x==1 || x==2) && (z==1 || z==2)),
        GRILLE((x,y,z) -> x==0 || y==0 || y==2 && x<=2);
        final long left, right;
        Form(MicroGrid.CellTest predicate) {
            right=MicroGrid.build(predicate);
            left=MicroGrid.build((x,y,z)->predicate.inside(3-x,y,z));
        }
        CellSnapshot cut(int x) { return new CellSnapshot(x<0 ? left : right,0,0); }
    }

    static Cell plate(BlockPos p,Block block,Form form) {
        return new Cell(p,block.getDefaultState(),form.cut(p.getX()));
    }

    static void finish(List<Cell> grid,int model,boolean create) {
        Block trim=create ? Blocks.WAXED_COPPER_BLOCK : switch(model) {
            case 0 -> Blocks.CYAN_CONCRETE;
            case 1 -> Blocks.ORANGE_CONCRETE;
            default -> Blocks.YELLOW_CONCRETE;
        };
        Block hull=create ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.WHITE_CONCRETE;
        Block dark=Blocks.GRAY_CONCRETE;
        for (int side:new int[]{-1,1}) {
            if (model==0) {
                // A low leading edge on the swept wing and twin canted tail fins.
                for (int u=1;u<=4;u++) grid.add(plate(new BlockPos(side*u,1,u-4),
                        u==3 ? trim : hull,Form.COWL));
                grid.add(plate(new BlockPos(5*side,1,1),trim,Form.CAP));
                grid.add(plate(new BlockPos(5*side,2,2),dark,Form.FIN));
                grid.add(plate(new BlockPos(5*side,3,2),trim,Form.FIN));
                grid.add(plate(new BlockPos(2*side,2,-1),trim,Form.CAP));
                grid.add(plate(new BlockPos(side,2,-2),hull,Form.COWL));
                grid.add(plate(new BlockPos(3*side,2,0),dark,Form.CAP));
                grid.add(plate(new BlockPos(4*side,2,1),hull,Form.FIN));
                if (side<0) module(grid,3*side,1,-2,ModWorldBlocks.SHIP_LASER);
                else grid.add(plate(new BlockPos(3*side,1,-2),dark,Form.VANES));
            } else if (model==1) {
                // Split toe plates, knee guards, exposed actuators, shoulder pauldrons and brow.
                for (int u=2;u<=4;u++) grid.add(plate(new BlockPos(side*u,0,-3),
                        u==3 ? trim : dark,Form.BOOT));
                grid.add(plate(new BlockPos(3*side,2,-2),hull,Form.COWL));
                grid.add(plate(new BlockPos(3*side,3,-3),trim,Form.RIB));
                grid.add(plate(new BlockPos(4*side,2,-1),trim,Form.STRUT));
                grid.add(plate(new BlockPos(3*side,4,-2),dark,Form.COWL));
                grid.add(plate(new BlockPos(5*side,4,-2),trim,Form.RIB));
                grid.add(plate(new BlockPos(5*side,5,-2),hull,Form.COWL));
                grid.add(plate(new BlockPos(5*side,7,-2),dark,Form.COWL));
                grid.add(plate(new BlockPos(5*side,8,-1),trim,Form.CAP));
                grid.add(plate(new BlockPos(4*side,8,-2),hull,Form.COWL));
                grid.add(plate(new BlockPos(3*side,8,-2),trim,Form.COWL));
                grid.add(plate(new BlockPos(2*side,8,-2),hull,Form.COWL));
                grid.add(plate(new BlockPos(side,7,-3),dark,Form.VISOR));
                grid.add(plate(new BlockPos(2*side,6,-3),trim,Form.VANES));
                grid.add(plate(new BlockPos(side,6,-3),hull,Form.CHINE));
                grid.add(plate(new BlockPos(6*side,7,0),trim,Form.GRILLE));
                module(grid,4*side,7,-2,side<0 ? ModWorldBlocks.SHIP_LASER : ModWorldBlocks.SHIP_ROCKET);
            } else {
                // A bevel across the cargo nose. Side radiators leave the walk-in aft ramp clear.
                for (int u=1;u<=3;u++) grid.add(plate(new BlockPos(side*u,5,-5),
                        u==3 ? trim : dark,Form.VISOR));
                grid.add(plate(new BlockPos(2*side,4,-5),hull,Form.CHINE));
                grid.add(plate(new BlockPos(3*side,4,-5),trim,Form.RIB));
                grid.add(plate(new BlockPos(4*side,4,-4),hull,Form.COWL));
                grid.add(plate(new BlockPos(5*side,5,-3),trim,Form.CAP));
                grid.add(plate(new BlockPos(5*side,5,-4),hull,Form.CAP));
                for (int v=-2;v<=2;v++) {
                    grid.add(plate(new BlockPos(6*side,4,v),v==0 ? trim : dark,Form.GRILLE));
                    grid.add(plate(new BlockPos((Math.abs(v)==2 ? 5 : 4)*side,6,v),v==0 ? trim : hull,Form.CAP));
                }
                grid.add(plate(new BlockPos(5*side,1,-5),trim,Form.BOOT));
                grid.add(plate(new BlockPos(5*side,2,-5),dark,Form.RIB));
                grid.add(plate(new BlockPos(5*side,2,5),trim,Form.CHINE));
                grid.add(plate(new BlockPos(5*side,4,3),hull,Form.CAP));
                module(grid,4*side,3,-4,ModWorldBlocks.SHIP_LASER);
            }
        }
        if (model==1) grid.add(plate(new BlockPos(0,7,-3),trim,Form.VISOR));
        if (model==2) grid.add(plate(new BlockPos(0,5,-5),trim,Form.VISOR));
    }
    private static void module(List<Cell> grid,int x,int y,int z,Block block) {
        grid.add(new Cell(new BlockPos(x,y,z),block.getDefaultState().with(Properties.FACING,Direction.NORTH)));
    }
}
