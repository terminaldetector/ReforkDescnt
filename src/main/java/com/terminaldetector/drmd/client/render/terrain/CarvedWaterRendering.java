package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.MicroWaterVolume;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;

/** Render only the remaining water volume, using Forge's active fluid textures and biome tint. */
public final class CarvedWaterRendering {
    private CarvedWaterRendering() {}

    public static boolean render(BlockRenderView world, BlockPos pos, VertexConsumer vertices, FluidState fluid) {
        var data = ForgeTerrainData.at(world, pos);
        if (data == null) return false;
        var sprites = ForgeHooksClient.getFluidSprites(world, pos, fluid);
        if (sprites.length == 0 || sprites[0] == null) return false;

        var sprite = sprites[0];
        int colour = IClientFluidTypeExtensions.of(fluid).getTintColor(fluid, world, pos);
        int light = WorldRenderer.getLightmapCoordinates(world, pos);
        float r = ((colour >>> 16) & 255) / 255f, g = ((colour >>> 8) & 255) / 255f, b = (colour & 255) / 255f;
        var volume = MicroWaterVolume.of(HybridTerrain.renderSnapshot(world, pos, data, net.minecraft.client.MinecraftClient.getInstance().world));
        for (var face : volume.faces(fluid.getHeight(world, pos), new AdjacentWater(world, pos))) {
            int dir = face.direction();
            float shade = dir == 1 ? 1 : dir == 0 ? .5f : dir < 4 ? .8f : .6f;
            float nx = dir == 4 ? -1 : dir == 5 ? 1 : 0;
            float ny = dir == 0 ? -1 : dir == 1 ? 1 : 0;
            float nz = dir == 2 ? -1 : dir == 3 ? 1 : 0;
            // Keep inside faces too. The native translucent fluid layer uses backface culling.
            for (int back = 0; back < 2; back++) for (int i = 0; i < 4; i++) {
                var p = face.points().get(back == 0 ? i : 3 - i);
                float sign = back == 0 ? 1 : -1;
                float u = (float)(dir < 4 ? p.x() : p.z()), v = (float)(dir < 2 ? p.z() : 1-p.y());
                vertices.vertex((float)((pos.getX() & 15) + p.x()), (float)((pos.getY() & 15) + p.y()),
                                (float)((pos.getZ() & 15) + p.z()))
                        .color(r * shade, g * shade, b * shade, (colour >>> 24) / 255f)
                        .texture(sprite.getFrameU(u), sprite.getFrameV(v)).light(light)
                        .normal(sign * nx, sign * ny, sign * nz);
            }
        }
        return true;
    }

    /** The 16 x 16 samples on one boundary share one neighbour and one immutable volume. */
    private static final class AdjacentWater implements MicroWaterVolume.Outside {
        private final BlockRenderView world;
        private final BlockPos origin;
        private final float[] heights = new float[6];
        private final MicroWaterVolume[] clipped = new MicroWaterVolume[6];
        private int visited;

        AdjacentWater(BlockRenderView world, BlockPos origin) {
            this.world = world;
            this.origin = origin;
        }

        @Override
        public boolean filled(int x, int y, int z) {
            Direction side = x < 0 ? Direction.WEST : x >= 16 ? Direction.EAST
                    : y < 0 ? Direction.DOWN : y >= 16 ? Direction.UP
                    : z < 0 ? Direction.NORTH : Direction.SOUTH;
            int index = side.ordinal();
            if ((visited & (1 << index)) == 0) {
                visited |= 1 << index;
                var pos = origin.offset(side);
                var state = world.getBlockState(pos);
                var fluid = state.getFluidState();
                if (!fluid.isIn(FluidTags.WATER)) return false;
                if (state.getBlock() instanceof CarvedBlock) {
                    var data = ForgeTerrainData.at(world, pos);
                    if (data == null) return false;
                    clipped[index] = MicroWaterVolume.of(HybridTerrain.renderSnapshot(world, pos, data, net.minecraft.client.MinecraftClient.getInstance().world));
                }
                heights[index] = fluid.getHeight(world, pos);
            }
            return (y & 15) / 16f < heights[index] && (clipped[index] == null
                    || clipped[index].empty(x & 15, y & 15, z & 15));
        }
    }
}
