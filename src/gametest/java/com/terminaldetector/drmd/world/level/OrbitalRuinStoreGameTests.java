package com.terminaldetector.drmd.world.level;

import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;

@GameTestPrefix("drmd.orbitalruinstoregametests")
public final class OrbitalRuinStoreGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE, batchId="orbital-ruin-storage")
    public void turnedDoorAndNativeBarrelsSurviveADecorationRetry(TestContext context) {
        var world = context.getWorld();
        var corner = context.getAbsolutePos(new BlockPos(2,2,2));
        var site = new OrbitalRuinStore.Site(corner.east(15), BlockRotation.CLOCKWISE_90);
        context.assertTrue(OrbitalRuinStore.place(world,site),"room must place from its real NBT");
        for (int z=13; z<=15; z++) {
            context.assertTrue(world.getBlockState(site.at(7,1,z)).isOf(Blocks.POLISHED_BASALT)
                && world.getBlockState(site.at(7,2,z)).isAir() && world.getBlockState(site.at(7,3,z)).isAir(),
                "walkable sill to the adjacent station deck at z="+z);
        }
        var barrelPos=site.at(3,2,2);
        var barrel=(BarrelBlockEntity)world.getBlockEntity(barrelPos);
        context.assertTrue(barrel != null && barrel.getLootTable() != null,"generated barrel retains its unopened loot table");
        barrel.generateLoot(null);
        context.assertTrue(!barrel.isEmpty(),"vanilla barrel rolls the supplied salvage loot");
        barrel.clear();
        var stairs=site.at(3,2,1);
        world.setBlockState(stairs,Blocks.RED_CONCRETE.getDefaultState(),3);
        context.assertTrue(!OrbitalRuinStore.place(world,site) && barrel.isEmpty() && barrel.getLootTable()==null
            && world.getBlockState(stairs).isOf(Blocks.RED_CONCRETE),"retry leaves opened loot and player edits intact");
        context.complete();
    }
}
