package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.enums.WallMountLocation;
import net.minecraft.util.math.Direction;

/** A dry mining bench in one of the side labs. Positions repeat every four decks and two laboratory bays. */
final class AbyssDrillBay {
    private static final int PITCH = 512;

    private AbyssDrillBay() {}

    // Keep an entire station inside the Abyss overlay, including its buried foot.
    private static boolean inBelt(int y) { return y >= -11_808 && y <= -504; }

    private static int height(int y) { return Math.floorMod(y + PITCH / 2, PITCH) - PITCH / 2; }

    static double benchDensity(int x, int y, int z) {
        if (!inBelt(y)) return -1;
        int dx = Math.floorMod(x, PITCH) - 176, dz = Math.floorMod(z, PITCH) - 192;
        if (Math.abs(dx) > 16 || Math.abs(dz) > 16) return -1;
        int h = height(y);
        // Keep a few solid lattice samples behind the controls. The base joins the existing lab floor.
        int distance = Math.min(10 - Math.max(Math.abs(dx), Math.abs(dz)), Math.min(h + 32, 8 - h));
        return Math.clamp(distance / 4.0, -1.0, 1.0);
    }

    static BlockState material(int x, int y, int z) {
        if (!inBelt(y)) return null;
        int dx = Math.floorMod(x, PITCH) - 176, dz = Math.floorMod(z, PITCH) - 192;
        if (Math.abs(dx) > 10 || Math.abs(dz) > 10) return null;
        int h = height(y);
        if (h < -30 || h > 8) return null;

        if (dx == 0 && dz == 6) {
            if (h == 0) return ModWorldBlocks.DRILL_RIG.getDefaultState();
            if (h == 1) return Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.SOUTH);
        }
        if (dx == 1 && dz == 6 && h == 0) return Blocks.LEVER.getDefaultState()
                .with(LeverBlock.FACE, WallMountLocation.WALL).with(LeverBlock.FACING, Direction.SOUTH);
        if (dx == -1 && dz == 6 && h == 0) return Blocks.BLAST_FURNACE.getDefaultState()
                .with(AbstractFurnaceBlock.FACING, Direction.SOUTH);
        // An open notch exposes the switch and both hatches in the same compartment.
        if (dx >= -2 && dx <= 3 && dz >= 7 && h >= 0 && h <= 3) return Blocks.AIR.getDefaultState();
        if (Math.abs(dx) <= 1 && Math.abs(dz - 6) <= 1 && h >= -6 && h <= -1) {
            if (dx == -1 && dz == 5) return Blocks.DEEPSLATE_COAL_ORE.getDefaultState();
            return h >= -3 ? Blocks.DEEPSLATE_IRON_ORE.getDefaultState() : Blocks.DEEPSLATE_COPPER_ORE.getDefaultState();
        }
        if (h == 2 && dz == 9 && (dx == -3 || dx == 4)) return Blocks.SEA_LANTERN.getDefaultState();
        return Blocks.POLISHED_DEEPSLATE.getDefaultState();
    }
}
