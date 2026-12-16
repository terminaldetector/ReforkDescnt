package com.terminaldetector.drmd.client.planet;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.util.Identifier;

/** Use the active pack's material grain. Resolve sprite bounds at draw time
 * so resource reloads need neither a mesh rebuild nor a private atlas copy. */
public final class HorizonMaterials {
    private static final Identifier GRASS = Identifier.of("minecraft","block/grass_block_top");
    private static final Identifier SAND = Identifier.of("minecraft","block/sand");
    private static final Identifier ROCK = Identifier.of("minecraft","block/stone");
    private static final Identifier ICE = Identifier.of("minecraft","block/packed_ice");
    private static final Identifier WATER = Identifier.of("minecraft","block/water_still");

    private HorizonMaterials() {}

    public static void bind(ShaderProgram program) {
        var atlas = MinecraftClient.getInstance().getBakedModelManager().getAtlas(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
        bounds(program,atlas,"GrassDetail",GRASS);
        bounds(program,atlas,"SandDetail",SAND);
        bounds(program,atlas,"RockDetail",ROCK);
        bounds(program,atlas,"IceDetail",ICE);
        bounds(program,atlas,"WaterDetail",WATER);
        program.addSampler("SurfaceAtlas",atlas.getGlId());
    }

    private static void bounds(ShaderProgram program,SpriteAtlasTexture atlas,String uniform,Identifier id) {
        var sprite = atlas.getSprite(id);
        var source = sprite.getContents();
        program.getUniform(uniform).set((float)sprite.getX(),(float)sprite.getY(),
                (float)source.getWidth(),(float)source.getHeight());
    }
}
