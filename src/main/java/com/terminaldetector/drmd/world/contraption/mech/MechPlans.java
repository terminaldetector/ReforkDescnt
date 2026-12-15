package com.terminaldetector.drmd.world.contraption.mech;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ThrusterMixer;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity.Cell;
import com.terminaldetector.drmd.world.contraption.BodyControlCore;
import com.terminaldetector.drmd.world.contraption.BodyShapeCodec;
import com.terminaldetector.drmd.world.contraption.BodyBlueprint;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;

/** Blueprints belong to this console. Persist only the normalized material grid, never
 * entity UUIDs, joint owners, inventories, controller state or world coordinates. */
public final class MechPlans {
    private MechPlans() {}
    private static String key(int model) {
        if (model < 3 || model > 5) throw new IllegalArgumentException("custom slot");
        return "drmdMech" + (model - 3);
    }
    private static NbtCompound data(ItemStack stack) {
        NbtComponent component = stack.get(DataComponentTypes.CUSTOM_DATA);
        return component == null ? new NbtCompound() : component.copyNbt();
    }
    public static boolean occupied(ItemStack stack, int model) {
        return model >= 3 && model <= 5 && data(stack).contains(key(model));
    }
    public static List<Cell> cells(ItemStack stack, int model, boolean create) {
        if (model < 3) return validate(MechChassis.build(model, create));
        var shape = data(stack).getCompound(key(model));
        if (shape.getLongArray("cuts").length > 2048 || shape.getList("palette",NbtElement.COMPOUND_TYPE).size() > 64
                || shape.getIntArray("positions").length > 512) throw new IllegalArgumentException("blueprint size");
        return validate(BodyShapeCodec.read(shape));
    }
    static void save(ItemStack stack, int model, List<Cell> grid) {
        var shape = BodyShapeCodec.write(validate(grid));
        if (shape.getList("palette",NbtElement.COMPOUND_TYPE).size() > 64)
            throw new IllegalArgumentException("palette size");
        var tag = data(stack);
        tag.put(key(model), shape);
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
    }
    private static List<Cell> validate(List<Cell> grid) {
        if (grid.isEmpty() || grid.size() > 512) throw new IllegalArgumentException("size");
        var motors = new ArrayList<Vec3>();
        BlockPos core = null;
        int x0=Integer.MAX_VALUE, y0=x0, z0=x0, x1=Integer.MIN_VALUE, y1=x1, z1=x1;
        for (var c : grid) {
            var p = c.pos();
            var state = c.state();
            if (!BlockBodyEntity.validLocal(p)
                    || !BlockBodyEntity.supports(state) || state.hasBlockEntity() || !state.getFluidState().isEmpty())
                throw new IllegalArgumentException("material");
            x0=Math.min(x0,p.getX()); y0=Math.min(y0,p.getY()); z0=Math.min(z0,p.getZ());
            x1=Math.max(x1,p.getX()); y1=Math.max(y1,p.getY()); z1=Math.max(z1,p.getZ());
            if (BodyControlCore.isCore(state)) {
                if (core != null) throw new IllegalArgumentException("multiple cores");
                core = p;
            }
            if (state.isOf(ModWorldBlocks.SHIP_THRUSTER))
                motors.add(new Vec3(p.getX()+.5,p.getY()+.5,p.getZ()+.5));
        }
        if (core == null || x1-x0>=16 || y1-y0>=16 || z1-z0>=16)
            throw new IllegalArgumentException("core or dimensions");
        new D6ThrusterMixer(motors,BodyControlCore.FORCE_PER_MOTOR);
        if (!BodyBlueprint.connected(grid,core)) throw new IllegalArgumentException("loose cells");
        var origin = new BlockPos(Math.floorDiv(x0+x1,2),y0,Math.floorDiv(z0+z1,2));
        return grid.stream().map(c -> new Cell(c.pos().subtract(origin),c.state(),c.cut())).toList();
    }

    /** The first cell is the rotor's downward bearing. Its full sweep is above the roof. */
    public static List<Cell> head(List<Cell> cells, int head) {
        if (head == 0 || cells.isEmpty()) return List.of();
        if (head != 1 && head != 2) throw new IllegalArgumentException("attachment");
        int top = cells.stream().mapToInt(c -> c.pos().getY()).max().orElseThrow();
        var drives = new HashSet<BlockPos>();
        for (var c : cells)
            if (c.state().isOf(ModWorldBlocks.ROTARY_DRIVE) && c.state().get(Properties.FACING)==Direction.UP)
                drives.add(c.pos().up());
        var mount = cells.stream().filter(c -> c.pos().getY()==top && drives.contains(c.pos())
                && c.state().isOf(ModWorldBlocks.MECHANICAL_BEARING) && c.state().get(Properties.FACING)==Direction.UP)
                .map(Cell::pos).min(BlockPos::compareTo).orElse(null);
        if (mount == null) return List.of();
        var rotor = new Cell(mount.up(), ModWorldBlocks.MECHANICAL_BEARING.getDefaultState()
                .with(Properties.FACING,Direction.DOWN));
        var p = mount.up(2);
        var lamp = Blocks.SEA_LANTERN.getDefaultState();
        var lens = Blocks.CYAN_STAINED_GLASS.getDefaultState();
        var frame = Blocks.DARK_PRISMARINE.getDefaultState();
        if (head == 2) return List.of(rotor,new Cell(p,lamp),new Cell(p.up(),lens),
                new Cell(p.east(),lens),new Cell(p.west(),frame),new Cell(p.up(2),lamp));
        return List.of(rotor,new Cell(p,ModWorldBlocks.SHIP_CAMERA.getDefaultState().with(Properties.FACING,Direction.NORTH)),
                MechPlating.plate(p.east(),Blocks.IRON_BLOCK,MechPlating.Form.SPAR),
                MechPlating.plate(p.west(),Blocks.IRON_BLOCK,MechPlating.Form.SPAR),new Cell(p.east(2),lens),new Cell(p.west(2),lens),
                new Cell(p.east(2).north(),lamp),new Cell(p.west(2).north(),lamp));
    }
}
