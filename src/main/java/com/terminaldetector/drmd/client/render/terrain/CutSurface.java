package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.Sprite;

/** The finish belongs to the original boundary. Resolve the substrate from the
 * live resource pack, never from the geometry cache or the saved block state. */
final class CutSurface {
    private CutSurface() {}

    static boolean interior(HybridMesh.Face face) {
        var p = face.vertices().getFirst().texturePosition();
        double plane = switch (face.direction()) {
            case 0, 1 -> p.y();
            case 2, 3 -> p.z();
            default -> p.x();
        };
        return plane > 0 && plane < 1;
    }

    private static Block substrate(Block block) {
        if (block == Blocks.POLISHED_ANDESITE) return Blocks.ANDESITE;
        if (block == Blocks.POLISHED_GRANITE) return Blocks.GRANITE;
        if (block == Blocks.POLISHED_DIORITE) return Blocks.DIORITE;
        if (block == Blocks.STONE_BRICKS || block == Blocks.MOSSY_STONE_BRICKS
                || block == Blocks.CRACKED_STONE_BRICKS) return Blocks.STONE;
        if (block == Blocks.MOSSY_COBBLESTONE) return Blocks.COBBLESTONE;
        if (block == Blocks.DEEPSLATE_BRICKS || block == Blocks.CRACKED_DEEPSLATE_BRICKS
                || block == Blocks.DEEPSLATE_TILES || block == Blocks.CRACKED_DEEPSLATE_TILES)
            return Blocks.DEEPSLATE;
        if (block == Blocks.WAXED_EXPOSED_COPPER || block == Blocks.WAXED_WEATHERED_COPPER
                || block == Blocks.WAXED_OXIDIZED_COPPER) return Blocks.COPPER_BLOCK;
        return null;
    }

    static Sprite inner(BlockState state) {
        var block = substrate(state.getBlock());
        if (block == null) return null;
        return MinecraftClient.getInstance().getBlockRenderManager()
                .getModel(block.getDefaultState()).getParticleSprite();
    }

    // UV1 is two signed shorts. Color.ba = 255,255 preserves the single-sprite format.
    static boolean fits(Sprite face, Sprite cut) {
        return cut == null || face.getAtlasId().equals(cut.getAtlasId())
                && cut.getX() <= Short.MAX_VALUE && cut.getY() <= Short.MAX_VALUE
                && face.getContents().getWidth() == cut.getContents().getWidth()
                && face.getContents().getHeight() == cut.getContents().getHeight()
                && cut.getContents().getWidth() <= 255 && cut.getContents().getHeight() <= 255;
    }
}
