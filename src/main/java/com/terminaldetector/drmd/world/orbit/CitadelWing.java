package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyLocalDoors;
import com.terminaldetector.drmd.world.contraption.BodyLocalHatches;
import com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One radial assembly per district. The same pristine cells supply the belt mesh and the
 * mutable BlockBody at handoff. No world reference, ticking model or second collision hull.
 * Local +X leads away from the spine. The butt joint is the west face of (0,0,0).
 */
public final class CitadelWing {
    private static final Map<Integer,List<BlockBodyEntity.Cell>> BLUEPRINTS = new ConcurrentHashMap<>();
    private static final int COUNT = 4;
    private static final int POWER = 0, PRODUCTION = 1, ARCHIVE = 2, COMMAND = 3;

    public static List<BlockBodyEntity.Cell> cells(int wing) {
        return BLUEPRINTS.computeIfAbsent(Objects.checkIndex(wing, COUNT), index -> new CitadelWing(index).build());
    }

    /** The switch rests on the equipment bus at the outboard end of the main hall. */
    public static BlockPos switchPos(int wing) {
        Objects.checkIndex(wing, COUNT);
        return CONSOLE;
    }

    /** Central cell at foot level in the five-wide security bay beyond the bridge. */
    public static BlockPos guardPos(int wing) {
        Objects.checkIndex(wing, COUNT);
        return new BlockPos(55, 1, 0);
    }

    private static final BlockPos CONSOLE = new BlockPos(75,2,0);
    private static final BlockPos[] MARKERS = {new BlockPos(75,2,-2),new BlockPos(75,2,2),
            new BlockPos(90,1,-6),new BlockPos(90,1,6)};

    /** Redundant cable runs feed the centre panel. One severed conduit leaves
     * the other supply in service. A torn or replaced panel cannot hold a claim. */
    static boolean panel(BlockBodyEntity body, int wing) {
        var state = body.getLocalBlock(CONSOLE);
        return state.isOf(Blocks.LEVER) && state.get(Properties.BLOCK_FACE)==BlockFace.FLOOR
                && body.getLocalBlock(CONSOLE.down()).isOf(accent(wing)) && body.localCut(CONSOLE.down())==null;
    }

    static boolean fed(BlockBodyEntity body, int wing) {
        if (body.getLocalBlock(BlockPos.ORIGIN).isAir() || !panel(body,wing)
                || !body.getLocalBlock(CONSOLE).get(Properties.POWERED)) return false;
        return cable(body,wing,-3) || cable(body,wing,3);
    }

    private static boolean cable(BlockBodyEntity body,int wing,int z) {
        var cell = new BlockPos.Mutable();
        var plating = accent(wing);
        for (int x=5;x<=43;x++) {
            cell.set(x,0,z);
            if (!body.getLocalBlock(cell).isOf(plating) || body.localCut(cell)!=null) return false;
        }
        return true;
    }

    /** The two panel lamps show the individual circuits. The external pair shows house power.
     * Never regenerate missing or carved hull cells. */
    static void indicate(BlockBodyEntity body,boolean powered,int circuits) {
        Map<BlockPos,BlockState> positions = null;
        for (int i=0;i<MARKERS.length;i++) {
            var marker=MARKERS[i];
            var current=body.getLocalBlock(marker);
            boolean lit=powered && (i>=2 || (circuits & (1<<i))!=0);
            if (!current.isOf(Blocks.REDSTONE_LAMP) || current.get(Properties.LIT)==lit || body.localCut(marker)!=null) continue;
            if (positions==null) positions=new HashMap<>();
            positions.put(marker,current.with(Properties.LIT,lit));
        }
        if (positions!=null) body.setLocalBlocks(positions);
    }

    static boolean passageSwitch(BlockBodyEntity body,BlockPos pos) {
        if (pos.getY()!=-6 || Math.abs(pos.getZ())!=6 || Math.abs(pos.getX()-70)!=1) return false;
        var state=body.getLocalBlock(pos);
        return state.isOf(Blocks.LEVER) && state.get(Properties.BLOCK_FACE)==BlockFace.WALL
                && state.get(Properties.HORIZONTAL_FACING)==(pos.getX()<70?Direction.WEST:Direction.EAST);
    }

    /** Both wall controls actuate the same moving bulkhead and hatch. Use the leaf's
     * actual position, since the manual emergency release also works during a blackout. */
    static boolean togglePassage(ServerPlayerEntity player,BlockBodyEntity body,int wing,BlockPos control) {
        var support=new BlockPos(70,-6,control.getZ());
        if (!passageSwitch(body,control) || !body.getLocalBlock(support).isOf(accent(wing))
                || body.localCut(support)!=null) return false;
        int side=Integer.signum(control.getZ());
        var pair=BodyLocalDoors.pair(body,new BlockPos(70,-7,side*7)).orElse(null);
        if (pair==null || pair.lower().getY()!=-7 || !pair.lowerState().isOf(Blocks.WARPED_DOOR)) return false;
        var edits=new HashMap<BlockPos,BlockState>();
        boolean open=!pair.lowerState().get(Properties.OPEN);
        if (!preparePassage(body,pair,open,edits)) return false;
        return BodyLocalDoors.canModify(player,body,edits.keySet()) && body.setLocalBlocks(edits);
    }

    private static boolean preparePassage(BlockBodyEntity body,BodyLocalDoors.Pair pair,boolean open,
                                          Map<BlockPos,BlockState> edits) {
        var access=new BlockBodyWorldAccess(body);
        int z=pair.lower().getZ();
        for (var cell : List.of(pair.lower(),pair.upper())) {
            var state=body.getLocalBlock(cell);
            if (state.get(Properties.OPEN)==open) continue;
            var next=state.with(Properties.OPEN,open);
            if (!access.canOccupyLocalBounds(BodyLocalDoors.collisionBounds(cell,next))) return false;
            edits.put(cell,next);
        }
        var hatch=new BlockPos(77,0,z);
        var state=body.getLocalBlock(hatch);
        if (state.isOf(Blocks.WARPED_TRAPDOOR) && BodyLocalHatches.supports(state) && state.get(Properties.OPEN)!=open) {
            var next=state.with(Properties.OPEN,open);
            if (!access.canOccupyLocalBounds(BodyLocalHatches.collisionBounds(hatch,next))) return false;
            edits.put(hatch,next);
        }
        for (int x : new int[]{69,71}) {
            var control=new BlockPos(x,-6,Integer.signum(z)*6);
            if (!passageSwitch(body,control)) continue;
            var lever=body.getLocalBlock(control);
            if (lever.get(Properties.POWERED)!=open) edits.put(control,lever.with(Properties.POWERED,open));
        }
        return true;
    }

    /** Only surviving reader banks can release their corresponding maintenance lanes. */
    static boolean openBypass(ServerPlayerEntity player,BlockBodyEntity body,int circuits) {
        var edits = new HashMap<BlockPos,BlockState>();
        for (int lane=0;lane<2;lane++) {
            if ((circuits & (1<<lane))==0) continue;
            var lower = new BlockPos(70,-7,lane==0?-7:7);
            var pair = BodyLocalDoors.pair(body,lower).orElse(null);
            if (pair==null || !pair.lower().equals(lower) || !pair.lowerState().isOf(Blocks.WARPED_DOOR)) continue;
            if (!preparePassage(body,pair,true,edits)) return false;
        }
        return edits.isEmpty() || BodyLocalDoors.canModify(player,body,edits.keySet()) && body.setLocalBlocks(edits);
    }

    private final Map<BlockPos,BlockState> grid = new LinkedHashMap<>();
    private final int wing;
    private final Block accent;

    private CitadelWing(int wing) {
        this.wing = wing;
        accent = accent(wing);
    }

    static Block accent(int wing) {
        return switch (wing) {
            case POWER -> Blocks.GOLD_BLOCK;
            case PRODUCTION -> Blocks.OXIDIZED_COPPER;
            case ARCHIVE -> Blocks.PRISMARINE_BRICKS;
            case COMMAND -> Blocks.DIAMOND_BLOCK;
            default -> throw new IllegalArgumentException("Invalid citadel district");
        };
    }

    private List<BlockBodyEntity.Cell> build() {
        bridge();
        hull();
        switch (wing) {
            case POWER -> generators();
            case PRODUCTION -> factory();
            case ARCHIVE -> vaults();
            case COMMAND -> observatory();
        }
        serviceLocks();
        var console = switchPos(wing);
        box(75,1,-2,75,1,2,Blocks.DARK_PRISMARINE);
        grid.put(console.down(), accent.getDefaultState());
        grid.put(console, Blocks.LEVER.getDefaultState().with(Properties.BLOCK_FACE, BlockFace.FLOOR)
                .with(Properties.HORIZONTAL_FACING, Direction.WEST).with(Properties.POWERED, true));
        for (int s : new int[]{-1, 1}) {
            // Operable hatches connect the main gallery to the lower maintenance loop.
            grid.put(new BlockPos(77,0,s*7), Blocks.WARPED_TRAPDOOR.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING, Direction.WEST));
        }
        for (var marker : MARKERS)
            grid.put(marker,Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true));
        return grid.entrySet().stream().map(e -> new BlockBodyEntity.Cell(e.getKey(),e.getValue())).toList();
    }

    private void put(int x, int y, int z, Block material) {
        grid.put(new BlockPos(x,y,z), material.getDefaultState());
    }

    private void box(int x0, int y0, int z0, int x1, int y1, int z1, Block material) {
        for (int x=x0;x<=x1;x++) for (int y=y0;y<=y1;y++) for (int z=z0;z<=z1;z++)
            put(x,y,z,material);
    }

    private void bridge() {
        // Narrow collars keep adjacent, orthogonally mounted bridges from overlapping.
        box(0,0,-1,4,0,1,Blocks.IRON_BLOCK);
        box(5,0,-4,43,0,4,Blocks.DARK_PRISMARINE);
        box(5,0,-2,43,0,2,Blocks.PRISMARINE_BRICKS);
        for (int s : new int[]{-1,1}) {
            box(5,0,s*3,43,0,s*3,accent);
            box(5,1,s*4,43,1,s*4,Blocks.IRON_BLOCK);
            box(8,8,s*4,43,8,s*4,Blocks.OXIDIZED_COPPER);
            box(8,-4,s*2,43,-4,s*2,Blocks.IRON_BLOCK);
            for (int x=8;x<44;x+=7) {
                box(x,2,s*4,x,7,s*4,Blocks.IRON_BLOCK);
                box(x,-3,s*2,x,-1,s*2,accent);
                put(x,1,s*4,Blocks.SEA_LANTERN);
            }
        }
        for (int x=8;x<44;x+=7) box(x,8,-3,x,8,3,Blocks.DARK_PRISMARINE);
        box(8,-4,-1,43,-4,1,Blocks.PRISMARINE_BRICKS);
        // Deliberately open underside entrance, leading into the service deck.
        box(8,8,-1,43,8,1,Blocks.CYAN_STAINED_GLASS);
    }

    private void hull() {
        // Recessed upper and lower storeys, deep belt armour and cut back corners.
        for (int y=-14;y<=17;y++) {
            int inset = y<=-12 || y>=15 ? 3 : y<=-9 || y>=12 ? 1 : 0;
            int halfX = 20-inset, halfZ = 18-inset;
            for (int x=64-halfX;x<=64+halfX;x++) {
                int dx = Math.abs(x-64);
                int reach = halfZ-Math.max(0,dx-(halfX-4));
                for (int z=-reach;z<=reach;z++) {
                    int dz = Math.abs(z);
                    boolean edge = dx==halfX || dz==reach;
                    boolean lip = y==-11 || y==-8 || y==11 || y==14;
                    if (y==0) {
                        put(x,y,z,dz==3 || dz==7 ? accent : dz<=2 ? Blocks.PRISMARINE_BRICKS : Blocks.DARK_PRISMARINE);
                    } else if (y==-14 || y==17) {
                        if (dx<=7 && dz<=5 && wing!=COMMAND) continue; // central vertical docking shaft
                        put(x,y,z,dx<=7 && dz<=5 ? Blocks.CYAN_STAINED_GLASS : Blocks.PRISMARINE_BRICKS);
                    } else if (edge || lip && (dx>=halfX-2 || dz>=reach-2)) {
                        if (x==44 && ((y>=1 && y<=7 && dz<=3) || (y>=-3 && y<=-1 && dz<=1))) continue;
                        if (x==84 && y>=1 && y<=8 && dz<=6) continue;
                        if (dz==18 && dx<=2 && y>=-7 && y<=-4) continue;
                        Block plate = lip ? Blocks.DARK_PRISMARINE : Blocks.PRISMARINE_BRICKS;
                        if (y==1 || y==-3 || y==10) plate=accent;
                        if (y>=4 && y<=7 && dx<16 && dx%8!=0) plate=Blocks.CYAN_STAINED_GLASS;
                        if (y==-6 && dx%6==0) plate=Blocks.SEA_LANTERN;
                        put(x,y,z,plate);
                    }
                }
            }
        }
        // External ribs, side airlocks and alternate entry from the outboard docking apron.
        for (int s : new int[]{-1,1}) {
            for (int x=48;x<=80;x+=8) {
                box(x,x==64?-3:-8,s*19,x,11,s*19,Blocks.IRON_BLOCK);
                put(x,8,s*19,Blocks.SEA_LANTERN);
            }
            box(61,-8,Math.min(s*17,s*22),67,-8,Math.max(s*17,s*22),Blocks.IRON_BLOCK);
            box(85,1,s*6,90,1,s*6,accent);
            box(84,1,s*7,84,8,s*7,Blocks.IRON_BLOCK);
            box(48,9,Math.min(s*14,s*17),80,9,Math.max(s*14,s*17),Blocks.IRON_BLOCK);
            box(49,-8,Math.min(s*5,s*9),79,-8,Math.max(s*5,s*9),Blocks.DARK_PRISMARINE);
            box(61,-8,Math.min(s*10,s*16),67,-8,Math.max(s*10,s*16),Blocks.DARK_PRISMARINE);
        }
        box(85,0,-6,90,0,6,Blocks.DARK_PRISMARINE);
        box(84,9,-7,84,9,7,Blocks.IRON_BLOCK);
        box(44,-4,-2,50,-4,2,Blocks.IRON_BLOCK);
        box(49,-8,-5,51,-8,5,Blocks.DARK_PRISMARINE);
        box(77,-8,-5,79,-8,5,Blocks.DARK_PRISMARINE);
        for (int step=0;step<4;step++) {
            box(51+step,-5-step,-2,51+step,-4-step,2,Blocks.PRISMARINE_BRICKS);
        }
        box(54,-8,-5,54,-8,5,Blocks.DARK_PRISMARINE);
        // Illuminated district count above both openings.
        for (int n=0;n<=wing;n++) for (int x : new int[]{44,84}) put(x,10,2*n-wing,Blocks.SEA_LANTERN);
    }

    private void serviceLocks() {
        for (int s : new int[]{-1,1}) {
            // Bulkhead with a walk-through door between the side landing and
            // the maintenance hatch. Two light strips orient a rolled pilot.
            for (int n=5;n<=9;n++) for (int y=-7;y<0;y++) {
                int z=s*n;
                if(n==7 && y<=-6) {
                    grid.put(new BlockPos(70,y,z),Blocks.WARPED_DOOR.getDefaultState()
                            .with(Properties.HORIZONTAL_FACING,Direction.EAST)
                            .with(Properties.DOOR_HINGE,s<0?DoorHinge.LEFT:DoorHinge.RIGHT)
                            .with(Properties.DOUBLE_BLOCK_HALF,y==-7?DoubleBlockHalf.LOWER:DoubleBlockHalf.UPPER));
                } else {
                    put(70,y,z,n==7 && y==-5 ? Blocks.SEA_LANTERN : y==-2 ? Blocks.CYAN_STAINED_GLASS
                            : n==6 || n==8 ? accent : Blocks.IRON_BLOCK);
                }
            }
            for (int x : new int[]{69,71}) {
                grid.put(new BlockPos(x,-6,s*6),Blocks.LEVER.getDefaultState()
                        .with(Properties.BLOCK_FACE,BlockFace.WALL)
                        .with(Properties.HORIZONTAL_FACING,x<70?Direction.WEST:Direction.EAST));
            }
            for (int x=67;x<=79;x+=3) put(x,-8,s*7,Blocks.SEA_LANTERN);
            // Cargo rails are outside the six-block-wide path between the hall and apron.
            for (int x=78;x<=89;x++) put(x,0,s*4,x%4==0?Blocks.SEA_LANTERN:accent);
            for(int x=80;x<=88;x+=4) {
                box(x,1,s*5,x,3,s*5,Blocks.IRON_BLOCK);
                put(x,4,s*5,Blocks.CYAN_STAINED_GLASS);
            }
        }
    }

    private void generators() {
        // Paired capacitor banks extend up through the roof to independent cooling heads.
        for (int s : new int[]{-1,1}) for (int x : new int[]{57,70}) {
            for (int y=-13;y<=22;y++) {
                int r = y==2 || y==7 || y==13 || y>=20 ? 3 : 2;
                for (int u=-r;u<=r;u++) for (int v=-r;v<=r;v++) {
                    int d=Math.abs(u)+Math.abs(v);
                    if (d>r+1 || y!=22 && d<r) continue;
                    put(x+u,y,10*s+v,y==21 || y==4 ? Blocks.SEA_LANTERN : r==3 ? accent : Blocks.IRON_BLOCK);
                }
            }
            put(x,22,10*s,Blocks.SEA_LANTERN);
        }
    }

    // The service volume is the two-block gap between each glass bed and its
    // crane. Sample in the moving assembly's frame so a banking dock works too.
    static boolean onServiceBed(BlockBodyEntity body,net.minecraft.util.math.Vec3d centre,int lines) {
        var cell=BlockPos.ofFloored(body.worldToLocal(centre));
        if(cell.getY()<5||cell.getY()>6||Math.abs(cell.getZ())!=11)return false;
        int lane=cell.getZ()<0?1:2;
        if((lines&lane)==0)return false;
        int x=cell.getX();
        if(x<53||x>75||(x-53)%10>2)return false;
        var pad=new BlockPos(x,4,cell.getZ());
        return body.getLocalBlock(pad).isOf(Blocks.CYAN_STAINED_GLASS)&&body.localCut(pad)==null
                &&body.getLocalBlock(pad.down()).isOf(Blocks.DARK_PRISMARINE)&&body.localCut(pad.down())==null;
    }

    private void factory() {
        // Separate overhead rail loops carry crane grips above the two assembly lines.
        for (int s : new int[]{-1,1}) {
            int z=s*11;
            for (int x : new int[]{50,78}) box(x,1,z,x,20,z,Blocks.IRON_BLOCK);
            box(50,20,z,78,20,z,accent);
            box(50,11,z,78,11,z,Blocks.DARK_PRISMARINE);
            for (int x=54;x<=74;x+=10) {
                box(x-3,1,z-2,x+3,1,z+2,Blocks.IRON_BLOCK);
                box(x-1,7,z-1,x+1,10,z+1,accent);
                box(x,5,z-2,x,7,z-2,Blocks.IRON_BLOCK);
                box(x,5,z+2,x,7,z+2,Blocks.IRON_BLOCK);
                put(x,7,z+2,Blocks.SEA_LANTERN);
                box(x-2,2,z-1,x+2,3,z+1,Blocks.DARK_PRISMARINE);
                box(x-1,4,z,x+1,4,z,Blocks.CYAN_STAINED_GLASS);
            }
            // Hanging service cages below the cargo bay.
            for (int x : new int[]{57,71}) {
                box(x-3,-19,z-2,x+3,-19,z+2,accent);
                for (int u : new int[]{-3,3}) for (int v : new int[]{-2,2})
                    box(x+u,-18,z+v,x+u,-14,z+v,Blocks.IRON_BLOCK);
            }
        }
    }

    private void vaults() {
        // Alternating aisle ends form a walkable archive maze on either side of the main lane.
        for (int s : new int[]{-1,1}) {
            for (int row=0;row<6;row++) {
                int x=49+row*5;
                int first=(row&1)==0?5:9;
                for (int i=first;i<first+9;i++) {
                    for (int y=1;y<=8;y++)
                        put(x,y,i*s, y%4==0 ? Blocks.IRON_BLOCK : (i+y)%5==0 ? Blocks.CYAN_STAINED_GLASS : Blocks.DARK_PRISMARINE);
                }
                put(x,5,first*s,Blocks.SEA_LANTERN);
            }
            for (int i=0;i<2;i++) {
                int x=51+i*26;
                box(x-1,-6,Math.min(s*19,s*21),x+1,9,Math.max(s*19,s*21),Blocks.DARK_PRISMARINE);
                box(x,0,s*21,x,8,s*21,Blocks.CYAN_STAINED_GLASS);
            }
        }
    }

    private void observatory() {
        // Command overlook, two antenna pylons and a glazed projecting lookout above the dock.
        for (int s : new int[]{-1,1}) {
            box(55,1,s*12,75,1,s*12,Blocks.IRON_BLOCK);
            for (int x=55;x<=75;x+=4) {
                box(x,2,s*12,x,3,s*12,Blocks.CYAN_STAINED_GLASS);
                put(x,2,s*11,Blocks.SEA_LANTERN);
                put(x,1,s*11,Blocks.DARK_PRISMARINE);
            }
            int z=s*11;
            box(64,2,z,64,23,z,Blocks.IRON_BLOCK);
            box(60,20,z,68,20,z,accent);
            put(64,24,z,Blocks.SEA_LANTERN);
        }
        box(78,10,-10,88,10,10,Blocks.IRON_BLOCK);
        box(78,15,-10,88,15,10,Blocks.DARK_PRISMARINE);
        box(88,11,-10,88,14,10,Blocks.CYAN_STAINED_GLASS);
        for (int s : new int[]{-1,1}) box(78,11,s*10,87,14,s*10,Blocks.CYAN_STAINED_GLASS);
        // Open the existing facade, so the lookout is actually accessible from the upper gallery.
        for (int x=78;x<=87;x++) for (int y=11;y<=14;y++) for (int z=-9;z<=9;z++)
            grid.remove(new BlockPos(x,y,z));
    }
}
