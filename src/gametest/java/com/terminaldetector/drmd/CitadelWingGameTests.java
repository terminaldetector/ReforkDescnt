package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyLocalHatches;
import com.terminaldetector.drmd.world.orbit.CitadelWing;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class CitadelWingGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "citadel-wing-access")
    public void fourConnectedAssembliesHaveReachableSwitchesAndServiceAccess(TestContext c) {
        var shapes = new HashSet<java.util.Set<BlockPos>>();
        var directions = Direction.values();
        for (int wing=0;wing<4;wing++) {
            var cells = CitadelWing.cells(wing);
            var grid = new HashMap<BlockPos,BlockState>();
            c.assertTrue(cells.size()<=16_000, "citadel assembly budget");
            for (var cell : cells) {
                var p = cell.pos();
                c.assertTrue(BlockBodyEntity.validLocal(p) && BlockBodyEntity.supports(cell.state())
                        && !cell.state().isAir(), "non-transferable citadel material");
                c.assertTrue(p.getX()>=0 && p.getX()<=90 && p.getY()>=-19 && p.getY()<=24
                        && Math.abs(p.getZ())<=(p.getX()<5 ? 1 : 22), "district exceeds its local admission box");
                c.assertTrue(grid.put(p,cell.state())==null, "duplicate citadel position");
            }
            c.assertTrue(shapes.add(grid.keySet()), "profile must differ beyond its palette");
            var missing = new HashSet<>(grid.keySet());
            var todo = new ArrayDeque<BlockPos>();
            c.assertTrue(missing.remove(BlockPos.ORIGIN), "missing bridge weld socket");
            todo.add(BlockPos.ORIGIN);
            while (!todo.isEmpty()) {
                var p = todo.remove();
                for (var d : directions) {
                    var q = p.offset(d);
                    if (missing.remove(q)) todo.add(q);
                }
            }
            c.assertTrue(missing.isEmpty(), "loose cells in pristine district " + wing + " count=" + missing.size());
            var guard = CitadelWing.guardPos(wing);
            for (var p : BlockPos.iterate(guard.add(-2,0,-2),guard.add(2,4,2)))
                c.assertTrue(!grid.containsKey(p), "garrison bay obstruction");
            var console = CitadelWing.switchPos(wing);
            var lever = grid.get(console);
            c.assertTrue(lever!=null && lever.isOf(Blocks.LEVER) && lever.get(Properties.POWERED)
                    && lever.get(Properties.BLOCK_FACE)==BlockFace.FLOOR && grid.containsKey(console.down()),
                    "working and supported switch");
            for (int x=0;x<=90;x++) {
                if (x==console.getX()) continue;
                var floor = new BlockPos(x,0,0);
                c.assertTrue(grid.containsKey(floor) && !grid.containsKey(floor.up()) && !grid.containsKey(floor.up(2)),
                        "no walking access to switch from dock or spine");
            }
            for (int x=8;x<=50;x++) {
                var floor = new BlockPos(x,-4,0);
                c.assertTrue(grid.containsKey(floor) && !grid.containsKey(floor.up()) && !grid.containsKey(floor.up(2)),
                        "underside bypass obstructed");
            }
            for (int z : new int[]{-7,7}) {
                var hatch = new BlockPos(77,0,z);
                c.assertTrue(BodyLocalHatches.supports(grid.get(hatch)) && grid.containsKey(hatch.down(8)),
                        "service hatch and landing");
            }
            System.out.println("CITADEL_WING_PASS district="+wing+" connected="+cells.size());
        }
        c.complete();
    }
}
