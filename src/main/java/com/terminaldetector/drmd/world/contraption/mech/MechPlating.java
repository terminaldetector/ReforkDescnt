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
        TOE((x,y,z) -> y<=z && (x==1 || x==2 || z>=1) && y<3),
        TREAD((x,y,z) -> y<3 || x==1 || x==2),
        ANKLE((x,y,z) -> y+z<=5 && y-z<=2 && x+y<=5),
        SHIN_FRONT((x,y,z) -> z+y>=3),
        SHIN_BACK((x,y,z) -> z+y<=3),
        THIGH_FRONT((x,y,z) -> z>=y),
        THIGH_BACK((x,y,z) -> z<=y),
        PISTON((x,y,z) -> x<2 && z+y>=1 && z+y<=5),
        PISTON_RETURN((x,y,z) -> x<2 && z-y>=-2 && z-y<=2),
        KEEL((x,y,z) -> y+z>=2 && x-z<3),
        SILL((x,y,z) -> z>=y+1 && y<2),
        GASKET((x,y,z) -> x>=2 && z>=y),
        BROW((x,y,z) -> y>0 && z>=y-1),
        PILLAR((x,y,z) -> x<=z && z>=y-1),
        FLASH((x,y,z) -> y==2 && z>=2 || y==1 && z==3),
        LOUVRE((x,y,z) -> (y==0 || y==3) && z>1 || x==0 && z==3),
        STEP((x,y,z) -> y==3 || z==0 || y==2 && x<3),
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
        if (model==1) {
            new Walker(grid,create).assemble();
            return;
        }
        Block trim=create ? Blocks.WAXED_COPPER_BLOCK : model==0 ? Blocks.CYAN_CONCRETE : Blocks.YELLOW_CONCRETE;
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
        if (model==2) grid.add(plate(new BlockPos(0,5,-5),trim,Form.VISOR));
    }

    /** Radii are in eighths of a block. Sample voxel centres across all neighbouring
     * cells before clipping each drum into the same quarter-grid used by the limbs. */
    enum Drum {
        KNEE, SHOULDER;

        long mask(int dx, int dy, int dz) {
            return MicroGrid.build((x,y,z) -> {
                int u = Math.abs(dx*8 + x*2 - 3);
                int v = dy*8 + y*2 - 3;
                int w = Math.abs(dz*8 + z*2 - 3);
                // A flanged transverse axle and a fore-aft capsule with rounded end caps.
                if (this==KNEE) u = Math.max(0,u-5);
                else w = Math.max(0,w-6);
                return u*u+v*v+w*w <= (this==KNEE ? 152 : 162);
            });
        }
    }

    private static final class Walker {
        private static final Block JOINT = Blocks.BLACK_CONCRETE;
        private static final Block SHELL = Blocks.GRAY_CONCRETE;
        private static final Block EDGE = Blocks.NETHERITE_BLOCK;
        private final Block trim, steel;
        private final List<Cell> grid;

        Walker(List<Cell> grid, boolean create) {
            this.grid=grid;
            trim = create ? Blocks.WAXED_COPPER_BLOCK : Blocks.ORANGE_CONCRETE;
            steel = create ? Blocks.POLISHED_ANDESITE : Blocks.LIGHT_GRAY_CONCRETE;
        }

        void assemble() {
            for (int side : new int[]{-1,1}) {
                leg(side);
                shoulder(side);
                cab(side);
            }
            add(0,9,-3,EDGE,Form.KEEL);
            add(0,11,-4,JOINT,Form.SILL);
            add(0,13,-3,EDGE,Form.BROW);
            add(0,14,-1,SHELL,Form.COWL);
            add(0,14,1,JOINT,Form.RIB);
            add(0,9,5,EDGE,Form.STEP);
        }

        private void add(int x,int y,int z,Block block,Form form) {
            grid.add(plate(new BlockPos(x,y,z),block,form));
        }

        private void drum(Drum shape,int side,int cy,int cz) {
            int cx = shape==Drum.KNEE ? 4 : 5;
            int depth = shape==Drum.KNEE ? 1 : 2;
            for (int dx=-1;dx<=1;dx++) for (int dy=-1;dy<=1;dy++) for (int dz=-depth;dz<=depth;dz++) {
                long mask=shape.mask(side*dx,dy,dz);
                if (mask==0) continue;
                var p = new BlockPos(side*(cx+dx),cy+dy,cz+dz);
                Block material;
                if (shape==Drum.KNEE) {
                    material = dx==1 && dz==0 && dy==0 ? trim : dx==0 ? SHELL : EDGE;
                } else {
                    material = dz==1 ? trim : dy>0 ? SHELL : EDGE;
                    if (dx==0 && dy==0 && dz==-2) {
                        grid.add(new Cell(p,Blocks.SEA_LANTERN.getDefaultState()));
                        continue;
                    }
                }
                grid.add(new Cell(p,material.getDefaultState(),mask==MicroGrid.FULL ? null : new CellSnapshot(mask,0,0)));
            }
        }

        private void leg(int side) {
            // Opposite feet lead/trail one block. Both soles stay on y=0.
            int ankle=1+side;
            int knee=ankle-3;
            int shin=4*side, thigh=3*side;
            for (int toe : new int[]{thigh,5*side}) {
                add(toe,0,ankle-4,EDGE,Form.TOE);
                add(toe,0,ankle-3,SHELL,Form.TREAD);
                add(toe,0,ankle-2,EDGE,Form.TREAD);
                add(toe,0,ankle-1,SHELL,Form.TREAD);
                add(toe,0,ankle,JOINT,Form.TREAD);
                add(toe,1,ankle-2,trim,Form.TOE);
                add(toe,1,ankle-1,EDGE,Form.COWL);
            }
            add(shin,0,ankle-1,JOINT,Form.TREAD);
            add(shin,0,ankle,EDGE,Form.TREAD);
            add(shin,0,ankle+1,SHELL,Form.ANKLE);
            add(shin,1,ankle-1,steel,Form.COWL);
            add(shin,1,ankle,EDGE,Form.ANKLE);

            // Separate load path and exposed piston. The slope changes at the knee.
            for (int i=0;i<2;i++) {
                int z=ankle-i;
                add(shin,2+i,z-1,SHELL,Form.SHIN_FRONT);
                add(shin,2+i,z,EDGE,Form.SHIN_BACK);
                add(5*side,2+i,z,steel,Form.PISTON);
                int rise=knee+i;
                add(thigh,7+i,rise,SHELL,Form.THIGH_FRONT);
                add(thigh,7+i,rise+1,EDGE,Form.THIGH_BACK);
                add(shin,7+i,rise,steel,Form.PISTON_RETURN);
            }
            drum(Drum.KNEE,side,5,knee);
            add(shin,5,knee-2,Blocks.LIGHT_BLUE_CONCRETE,Form.FLASH);
            add(2*side,8,knee+2,EDGE,Form.THIGH_BACK);
            add(2*side,8,knee+1,SHELL,Form.THIGH_FRONT);
        }

        private void shoulder(int side) {
            int arm=5*side;
            drum(Drum.SHOULDER,side,11,0);
            add(arm,11,-3,JOINT,Form.LOUVRE);
            add(arm,9,0,EDGE,Form.STRUT);
            add(arm,9,-1,SHELL,Form.KEEL);
            add(arm,8,-1,EDGE,Form.CHINE);
            add(arm,8,-2,SHELL,Form.COWL);
            add(6*side,8,-1,trim,Form.CAP);
            module(grid,arm,8,-3,side<0 ? ModWorldBlocks.SHIP_LASER : ModWorldBlocks.SHIP_ROCKET);
        }

        private void cab(int side) {
            int flank=2*side;
            add(side,9,-3,SHELL,Form.KEEL);
            add(flank,9,-2,EDGE,Form.KEEL);
            add(side,10,-4,EDGE,Form.CHINE);
            add(flank,10,-3,Blocks.LIGHT_BLUE_CONCRETE,Form.FLASH);
            add(side,11,-4,JOINT,Form.SILL);
            add(flank,11,-3,EDGE,Form.PILLAR);
            add(side,12,-3,JOINT,Form.GASKET);
            add(flank,12,-2,SHELL,Form.PILLAR);
            add(side,13,-3,EDGE,Form.BROW);
            add(flank,13,-2,trim,Form.CAP);
            add(flank,13,-1,SHELL,Form.CHINE);
            add(flank,13,0,SHELL,Form.CAP);
            add(flank,13,1,EDGE,Form.CAP);
            add(side,14,0,EDGE,Form.CAP);
            add(3*side,11,-1,steel,Form.SPAR);
            add(3*side,11,1,steel,Form.SPAR);
            add(flank,10,3,EDGE,Form.GRILLE);
            add(flank,12,2,SHELL,Form.CAP);
            add(side,9,5,trim,Form.STEP);
        }
    }

    private static void module(List<Cell> grid,int x,int y,int z,Block block) {
        grid.add(new Cell(new BlockPos(x,y,z),block.getDefaultState().with(Properties.FACING,Direction.NORTH)));
    }
}
