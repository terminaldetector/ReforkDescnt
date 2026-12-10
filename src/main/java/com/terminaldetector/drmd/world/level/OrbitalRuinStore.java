package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.mixin.NativeCubeFeatureOwner;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.structure.StructurePlacementData;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;

/** One single-cube vanilla structure at the working deck of an engineered orbital dock. */
public final class OrbitalRuinStore {
    private static final Identifier TEMPLATE = Identifier.of("drmd","orbital_ruins/salvage_store");
    private static final Vec3i SIZE = new Vec3i(15,8,15);
    private static final int CHUNKS_PER_CELL = EngineeredLandscape.ORBITAL_PITCH / 16;
    private static final int WRITE_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private OrbitalRuinStore() {}

    record Site(BlockPos origin, BlockRotation rotation) {
        BlockPos at(int x, int y, int z) {
            return origin.add(new BlockPos(x,y,z).rotate(rotation));
        }
    }

    /** The same 768-block station grid, height variation and axis swap as EngineeredLandscape.orbitalSolid. */
    static Site site(ChunkPos chunk, int band) {
        int col = Math.floorDiv(chunk.x,CHUNKS_PER_CELL), row = Math.floorDiv(chunk.z,CHUNKS_PER_CELL);
        int hash = EngineeredLandscape.orbitalHash(col,band,row);
        boolean turned = (hash & 1) != 0;
        if (Math.floorMod(chunk.x,CHUNKS_PER_CELL) != (turned ? 24 : 29) || Math.floorMod(chunk.z,CHUNKS_PER_CELL) != (turned ? 29 : 23)) return null;
        int baseY = EngineeredLandscape.orbitalDockY(band,hash) - 16;
        // The entire room and its door sill must be writable in the same FEATURES transaction.
        if (Math.floorMod(baseY,16) + SIZE.getY() > 16) return null;
        return new Site(new BlockPos(chunk.getStartX() + (turned ? 15 : 0),baseY,chunk.getStartZ()),
            turned ? BlockRotation.CLOCKWISE_90 : BlockRotation.NONE);
    }

    public static void decorate(StructureWorldAccess region, ChunkPos chunk) {
        int x = Math.floorMod(chunk.x,CHUNKS_PER_CELL), z = Math.floorMod(chunk.z,CHUNKS_PER_CELL);
        if (!(x == 29 && z == 23 || x == 24 && z == 29)) return;
        var world = region.toServerWorld();
        if (!world.getDimensionEntry().matchesKey(WorldGenerationProfile.Preset.ORBITAL_RUINS.dimensionType())) return;
        for (int band=0; band<EngineeredLandscape.ORBITAL_BANDS; band++) {
            Site site = site(chunk,band);
            if (site == null || region.isOutOfHeightLimit(site.origin()) || region.isOutOfHeightLimit(site.origin().up(7))) continue;
            if (region instanceof NativeCubeFeatureOwner cubic && !cubic.drmd$ownsFeature(site.origin())) continue;
            place(region, site);
        }
    }

    /** Writes the new generation region only. Saving the native FEATURES stage prevents population on reload. */
    static boolean place(StructureWorldAccess region, Site site) {
        BlockPos far = site.at(14,7,15);
        var bounds = BlockBox.create(site.origin(),far);
        if (!region.isValidForSetBlock(site.origin()) || !region.isValidForSetBlock(far)) return false;
        // An overlapping decoration retry must leave opened barrels and later edits intact.
        // The native FEATURES save stage supplies the durable protection even when the room is dismantled.
        if (region.getBlockState(site.at(8,0,8)).isOf(Blocks.POLISHED_TUFF)
                || region.getBlockState(site.at(3,2,2)).hasBlockEntity()
                || region.getBlockState(site.at(11,2,2)).hasBlockEntity()) return false;
        var template = region.toServerWorld().getStructureTemplateManager().getTemplate(TEMPLATE).orElse(null);
        if (template == null || !SIZE.equals(template.getSize())) return false;
        var placement = new StructurePlacementData().setBoundingBox(bounds).setRotation(site.rotation())
            .setIgnoreEntities(true).setUpdateNeighbors(true);
        var random = Random.create(region.getSeed() ^ site.origin().asLong());
        if (!template.place(region,site.origin(),site.origin(),placement,random,WRITE_FLAGS)) return false;
        // The donor door ends at z=14. The last row of this cube bridges its sill to the main dock deck.
        for (int x=6; x<=8; x++) {
            region.setBlockState(site.at(x,1,15), Blocks.POLISHED_BASALT.getDefaultState(), WRITE_FLAGS);
            for (int y=2; y<=4; y++) region.setBlockState(site.at(x,y,15), Blocks.AIR.getDefaultState(), WRITE_FLAGS);
        }
        return true;
    }
}
