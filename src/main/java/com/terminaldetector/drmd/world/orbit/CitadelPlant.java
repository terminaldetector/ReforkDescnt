package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** The outboard machinery has two independent circuits, one on each side of the hall.
 * Only check the actual switching equipment, rails and transducers, never the entire hull.
 * A missing, carved or incorrectly rebuilt part breaks that circuit until physically repaired. */
final class CitadelPlant {
    record Part(BlockPos cell, Block material) {}

    private static List<Part> circuit(int wing, int s) {
        var parts = new ArrayList<Part>();
        switch (wing) {
            case 0 -> {
                for (int x : new int[]{57,70}) {
                    int z = 10*s;
                    parts.add(new Part(new BlockPos(x,22,z),Blocks.SEA_LANTERN));
                    // This run follows the widening rings of each heat exchanger.
                    for (int y=2;y<=21;y++) {
                        boolean rim=y==2 || y==7 || y==13 || y>=20;
                        var material=y==21 || y==4 ? Blocks.SEA_LANTERN : rim ? Blocks.GOLD_BLOCK : Blocks.IRON_BLOCK;
                        parts.add(new Part(new BlockPos(x+(rim?3:2),y,z),material));
                    }
                }
            }
            case 1 -> {
                int z=11*s;
                for (int x=50;x<=78;x++) {
                    parts.add(new Part(new BlockPos(x,20,z),Blocks.OXIDIZED_COPPER));
                    parts.add(new Part(new BlockPos(x,11,z),Blocks.DARK_PRISMARINE));
                }
                for (int x=54;x<=74;x+=10) {
                    parts.add(new Part(new BlockPos(x,10,z),Blocks.OXIDIZED_COPPER));
                    parts.add(new Part(new BlockPos(x,7,z+2),Blocks.SEA_LANTERN));
                }
            }
            case 2 -> {
                for (int row=0;row<6;row++) {
                    var reader = new BlockPos(49+5*row,5,s*((row&1)==0?5:9));
                    parts.add(new Part(reader,Blocks.SEA_LANTERN));
                    parts.add(new Part(reader.down(),Blocks.IRON_BLOCK));
                }
            }
            case 3 -> {
                for (int y=2;y<=24;y++) {
                    var material=y==24 ? Blocks.SEA_LANTERN : y==20 ? Blocks.DIAMOND_BLOCK : Blocks.IRON_BLOCK;
                    parts.add(new Part(new BlockPos(64,y,11*s),material));
                }
            }
            default -> throw new IllegalArgumentException("Unknown district");
        }
        return List.copyOf(parts);
    }

    private static final List<List<Part>> CIRCUITS = java.util.stream.IntStream.range(0,8)
            .mapToObj(i -> circuit(i/2,(i&1)==0?-1:1)).toList();

    static Part fault(BlockBodyEntity body, int wing, int lane) {
        for (var part : CIRCUITS.get(wing*2+lane)) {
            if (!body.getLocalBlock(part.cell()).isOf(part.material()) || body.localCut(part.cell())!=null) return part;
        }
        return null;
    }

    private CitadelPlant() {}
}
