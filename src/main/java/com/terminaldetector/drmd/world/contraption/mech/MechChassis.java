package com.terminaldetector.drmd.world.contraption.mech;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.reactor.ReactorControlBlock;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Editable, face-connected starter hulls. The forward axis is -Z, the boarding side is +Z. */
public final class MechChassis {
    private final List<BlockBodyEntity.Cell> cells = new ArrayList<>();
    private final Map<Character, BlockState> palette;

    public static List<BlockBodyEntity.Cell> build(int model, boolean create) {
        MechChassis hull = new MechChassis(create, model == 1);
        switch (model) {
            case 0 -> hull.swift();
            case 1 -> hull.walker();
            case 2 -> hull.atlas();
            default -> throw new IllegalArgumentException("Unknown chassis " + model);
        }
        MechPlating.finish(hull.cells,model,create);
        return List.copyOf(hull.cells);
    }

    private MechChassis(boolean create, boolean walker) {
        palette = Map.of(
            'A', material(create, walker ? Blocks.POLISHED_ANDESITE : Blocks.IRON_BLOCK, "andesite_casing"),
            '#', material(create, walker ? Blocks.NETHERITE_BLOCK : Blocks.DARK_PRISMARINE, "industrial_iron_block"),
            '+', material(create, walker ? Blocks.WAXED_COPPER_BLOCK : Blocks.OXIDIZED_COPPER, "brass_casing"),
            'G', material(create, walker ? Blocks.TINTED_GLASS : Blocks.CYAN_STAINED_GLASS, "framed_glass"),
            '*', Blocks.SEA_LANTERN.getDefaultState(),
            'T', ModWorldBlocks.SHIP_THRUSTER.getDefaultState(),
            'C', ModWorldBlocks.SHIP_CONTROL_CORE.getDefaultState().with(ReactorControlBlock.LINKED,true),
            'V', ModWorldBlocks.SHIP_CAMERA.getDefaultState().with(Properties.FACING, Direction.NORTH),
            'D', ModWorldBlocks.ROTARY_DRIVE.getDefaultState().with(Properties.FACING, Direction.UP).with(Properties.POWER, 4),
            'B', ModWorldBlocks.MECHANICAL_BEARING.getDefaultState().with(Properties.FACING, Direction.UP)
        );
        for (var state : palette.values()) {
            if (!BlockBodyEntity.supports(state) || state.getRenderType() != BlockRenderType.MODEL) {
                throw new IllegalStateException("Unsupported chassis material " + state);
            }
        }
    }

    private static BlockState material(boolean create, Block nativeBlock, String path) {
        if (!create) return nativeBlock.getDefaultState();
        Identifier id = Identifier.of("create", path);
        if (!Registries.BLOCK.containsId(id)) throw new IllegalStateException("Missing chassis material " + id);
        return Registries.BLOCK.get(id).getDefaultState();
    }

    // Rows run from nose to stern. Each row is centred on the bearing axis.
    private void layer(int y, int firstZ, String... rows) {
        for (int i = 0; i < rows.length; i++) {
            String row = rows[i];
            for (int x = 0; x < row.length(); x++) {
                char symbol = row.charAt(x);
                if (symbol == '.') continue;
                BlockPos pos = new BlockPos(x - row.length() / 2, y, firstZ + i);
                var state=symbol=='R' ? ModWorldBlocks.REACTOR_CORE.getDefaultState() : palette.get(symbol);
                cells.add(new BlockBodyEntity.Cell(pos,state));
            }
        }
    }

    // Стриж. Swept spars carry the outboard thrusters, leaving the centre deck open.
    private void swift() {
        layer(0, -1,
            "...T.#.T...",
            "....###....",
            ".....#.....",
            ".T.......T.");
        layer(1, -3,
            ".....V.....",
            "....*A*....",
            "...+AAA+...",
            "..A#####A..",
            ".A+..R..+A.",
            "*A..AAA..A*",
            ".+...+...+.");
        layer(2, -2,
            ".....G.....",
            "....GGG....",
            "....A+A....",
            "....#C#....",
            ".+.......+.",
            ".A.......A.");
        layer(3, 0,
            ".....D.....",
            "...........",
            "...........",
            ".*.......*.");
        layer(4, 0, "B");
    }

    // Шагомер. A stepped windscreen over the forward camera. The aft deck climbs
    // to the pilot station between the two shoulder bridges. Legs live in MechPlating.
    private void walker() {
        layer(9, -2,
            "###",
            "A#R#A",
            "+#####+",
            "A#####A",
            "T###T",
            "A#A",
            "###");
        layer(10, -4,
            "V",
            "#A#",
            "+###+",
            "T#.C.#T",
            "A#...#A",
            "T#...#T",
            "#...#");
        layer(11, -3,
            "GGG",
            "A...A",
            "#...#",
            "+#...#+",
            "#...#",
            "*...*");
        layer(12, -2,
            "GGG",
            "A...A",
            "##.##",
            "#...#");
        layer(13, -2,
            "###",
            "A#A",
            "#+#",
            "###");
        layer(14, 0, "D");
        layer(15, 0, "B");
    }

    // Атлас. Four wide landing pads, twin cargo rails and a three-wide aft loading ramp.
    private void atlas() {
        layer(0, -5,
            ".##.......##.",
            "###.......###",
            ".##.......##.",
            ".............",
            ".............",
            ".............",
            ".............",
            ".............",
            ".##.......##.",
            "###.......###",
            ".##.......##.");
        layer(1, -4,
            ".+A.......A+.",
            ".A#.......#A.",
            ".............",
            ".............",
            ".............",
            ".............",
            ".............",
            ".A#.......#A.",
            ".+A.......A+.");
        layer(2, -4,
            ".*+.......+*.",
            ".##.......##.",
            ".............",
            ".............",
            ".............",
            ".............",
            ".............",
            ".##.......##.",
            ".*+.......+*.");
        layer(3, -3,
            ".AT##...##TA.",
            ".+#########+.",
            ".T..#...#..T.",
            "....#...#....",
            ".T..#...#..T.",
            ".+#########+.",
            ".AT##...##TA.");
        layer(4, -5,
            ".....+V+.....",
            "...*AAAAA*...",
            "..AA#####AA..",
            ".AA#AARAA#AA.",
            ".+#A#####A#+.",
            ".A#A#####A#A.",
            ".+#A#####A#+.",
            ".AA#AAAAA#AA.",
            "..AA#AAA#AA..",
            "....A+++A....",
            ".....###.....");
        layer(5, -4,
            "...+GGGGG+...",
            "..AA.....AA..",
            ".A+A..C..A+A.",
            ".#.#.....#.#.",
            ".#.#.....#.#.",
            ".#.#.....#.#.",
            ".A+A.....A+A.",
            "..A#+...+#A..",
            "....*...*....");
        layer(6, -4,
            "....+GGG+....",
            "...G.....G...",
            "..+G.....G+..",
            "...G.....G...",
            "...A.....A...",
            "...G.....G...",
            "..+G.....G+..",
            "...A+...+A...");
        layer(7, -3,
            "...A+++++A...",
            "...AA###AA...",
            "...AA#A#AA...",
            "...+A#D#A+...",
            "...AA#A#AA...",
            "...AA###AA...",
            "...A+++++A...");
        layer(8, 0, "B");
    }
}
